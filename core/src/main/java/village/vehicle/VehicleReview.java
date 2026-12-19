package village.vehicle;

import com.badlogic.gdx.Gdx;
import village.dev.FrameCapture;
import village.dev.FrameMetrics;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Locale;

final class VehicleReview implements AutoCloseable {
    private static final int SAMPLES=180;
    private record Shot(String name,Runnable setup) {}

    private final VehiclePreparationLab lab;
    private final VehicleUi ui;
    private final Path output;
    private final FrameMetrics metrics=new FrameMetrics(SAMPLES);
    private final ArrayDeque<Shot> shots=new ArrayDeque<>();
    private final StringBuilder fitCsv=new StringBuilder("profile,seat,sx,sy,sz,roof_gap_m,door_proxy_gap_m,dash_proxy_gap_m,hand_socket_gap_m,foot_socket_gap_m,sole_floor_gap_m,wheel_proxy_overlap_m,arm_proxy_overlap_m,head_top_m,center_x_m,torso_depth,arm_stretch\n");
    private final StringBuilder perfCsv=new StringBuilder("mode,renderer,width,height,samples,mean_ms,p95_ms,fps,draws_min,draws_max,rss_mib,heap_used_mib\n");
    private Shot active;
    private int frames, benchmark;
    private String mode;
    private int fitIndex=-1;

    VehicleReview(VehiclePreparationLab lab,VehicleUi ui,Path output) {
        this.lab=lab;
        this.ui=ui;
        this.output=output;
        add("01-source",()->ui.click("raw"));
        add("02-prepared",()->ui.click("raw"));
        add("03-front",()->lab.view("front"));
        add("04-rear",()->lab.view("rear"));
        add("05-side",()->lab.view("side"));
        add("05-wheel-detail",()->lab.view("wheel"));
        add("05-headlamp-detail-off",()->lab.view("lamps"));
        add("05-tail-light-detail",()->lab.view("tail-lamps"));
        add("06-doors",()->{ ui.click("open-all");lab.viewAngle(57,21,7.8f); });
        add("07-trunk",()->{ui.click("close-all");lab.view("cargo");});
        add("08-hood",()->{lab.view("orbit");ui.click("close-all");ui.click("joint-4");lab.viewAngle(-62,32,7.8f);});
        add("09-interior",()->{ui.click("close-all");lab.view("inside");});
        add("09-instruments",()->lab.view("instruments"));
        add("10-guides",()->{lab.view("orbit");lab.openAll(true);lab.toggleDebug();});
        add("11-mid-lod",()->{lab.toggleDebug();lab.openAll(false);lab.cycleLod();});
        add("11-low-lod",lab::cycleLod);
        add("12-lights",()->{lab.vehicle().lod(0);lab.toggleLights();lab.view("front");});
        add("12-headlamp-detail-on",()->lab.view("lamps"));
        for (int i=0;i<lab.definition().paints().size();i++) {
            int paint=i;
            add("paint-"+i,()->{lab.view("orbit");ui.click("paint-"+paint);});
        }

        add("13-exit",()-> {
            lab.paint(0); lab.toggleLights();
            lab.occupant(0,false,true);
            lab.view("fit");
        });
        add("14-bench-empty",()->{
            lab.occupant(0,false,false);
            lab.openAll(false);
            lab.view("orbit");
            lab.vehicle().settle();
            lab.vehicle().verifyClosedPanels();
            mode="empty";
        });
        add("14-bench-without-reflections",()->{
            lab.reflections(false);
            mode="empty-no-reflections";
        });
        add("14-bench-without-effects",()->{
            lab.shadows(false);
            mode="empty-no-reflections-no-shadows";
        });

        String[] cases={"175cm","122cm","222cm","full","belly-short-arms","large-head"};
        for (int i=0;i<cases.length;i++) {
            int profile=i;
            add("fit-"+cases[i],()->{
                if (profile==0) {
                    lab.reflections(true);
                    lab.shadows(true);
                    ui.click("tab-1");
                }
                lab.selectSeat(0);
                ui.click("profile-"+profile);
                lab.openAll(false);
                lab.occupant(0,true,true);
                lab.view("fit");
                fitIndex=profile;
            });
        }
        add("fit-122cm-eye",()->{lab.profile(1);lab.openAll(false);lab.view("inside");});
        add("fit-222cm-eye",()->{lab.profile(2);lab.view("inside");});
        add("fit-belly-controls",()->{lab.profile(4);lab.view("hands");lab.toggleDebug();});
        add("15-loaded-profile",()->{
            lab.toggleDebug();
            Path fixture=Path.of("game/captures/character-creator/playtest");
            if (!lab.load(fixture)) throw new IllegalStateException("Could not load Character Creator capture "+fixture);
            lab.view("fit");
        });
        add("15-steering",()->{
            lab.profile(0);
            lab.steerSlider(.66);
            lab.view("fit");
        });
        add("15-driver-controls",()->{ui.click("tab-2");lab.openAll(false);lab.view("hands");});
        add("15-driver-controls-left-lock",()->{lab.steerSlider(-1);lab.view("hands");});
        add("16-full-left",()->{
            lab.steerSlider(0);
            for (int i=0;i<4;i++) {
                lab.selectSeat(i);
                lab.profile(new int[]{0,2,5,3}[i]);
                lab.occupant(i,true,false);
            }
            lab.openAll(false);
            for (int i=0;i<4;i++) lab.vehicle().open(i,true);
            lab.selectSeat(0);
            lab.view("fit");
            fitIndex=6;
        });
        add("17-full-right",()->lab.viewAngle(-72,18,6.2f));
        add("18-full-rear",()->lab.viewAngle(152,22,6.7f));
        add("18-all-passengers",()->{ lab.openAll(false); lab.view("top"); });
        add("18-cabin-clearance",()->{lab.toggleDebug();lab.view("top");});
        add("19-bench-full",()->{
            lab.toggleDebug();
            lab.openAll(false);
            lab.view("orbit");
            mode="four-occupants";
        });
        add("20-bench-steering",()->{
            lab.view("fit");
            mode="steering-four-occupants";
        });
        next();
    }

    private void add(String name,Runnable setup) { shots.add(new Shot(name,setup)); }

    private void next() {
        active=shots.pollFirst();
        if (active==null) {
            write("fit.csv",fitCsv.toString());
            write("performance.csv",perfCsv.toString());
            System.out.print(perfCsv);
            Gdx.app.exit();
            return;
        }
        frames=0;
        benchmark=0;
        fitIndex=-1;
        active.setup.run();
        ui.refresh();
        lab.settle();
        metrics.reset();
    }

    void startFrame() {
        metrics.startFrame();
        if ("steering-four-occupants".equals(mode)) lab.steerSlider(Math.sin(frames*.068)*.85);
    }

    void finishFrame(long start) {
        if (active==null) return;
        if (++frames==8) {
            FrameCapture.save(output.resolve(active.name+".png"));
            if (fitIndex>=0) collectFit(fitIndex);
            if (mode==null) {
                next();
                return;
            }
        }
        if (mode==null) return;
        Gdx.gl.glFinish();
        if (++benchmark<=65 || !metrics.addFrame((System.nanoTime()-start)/1e6)) return;
        var p=metrics.summary();
        Runtime rt=Runtime.getRuntime();
        perfCsv.append(String.format(Locale.ROOT,"%s,%s,%d,%d,%d,%.3f,%.3f,%.2f,%d,%d,%.1f,%.1f%n",
            mode,Gdx.graphics.getGLVersion().getRendererString(),Gdx.graphics.getBackBufferWidth(),
            Gdx.graphics.getBackBufferHeight(),SAMPLES,p.meanMs(),p.p95Ms(),1000/p.meanMs(),p.minimumDraws(),
            p.maximumDraws(),rss(),(rt.totalMemory()-rt.freeMemory())/1048576d));
        mode=null;
        next();
    }

    private void collectFit(int profile) {
        int n=profile==6?lab.definition().seats().size():1;
        for (int i=0;i<n;i++) {
            var fit=lab.fit(i);
            var outcome=lab.result(i);
            var s=fit.scale();
            fitCsv.append(String.format(Locale.ROOT,"%s,%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f%n",profile,
                lab.definition().seats().get(i).id(),s.x,s.y,s.z,fit.roofGap(),fit.doorGap(),fit.dashGap(),
                outcome.handGap(),outcome.footGap(),outcome.soleGap(),lab.definition().seats().get(i).driver()?lab.wheelOverlap():0,
                outcome.armOverlap(),outcome.head().max.y,fit.pelvis().x,fit.torsoDepth(),outcome.armStretch()));
            if (!Float.isFinite(outcome.handGap()) || !Float.isFinite(outcome.footGap())) {
                throw new IllegalStateException("Non-finite pose for profile "+profile);
            }
        }
    }

    private static double rss() {
        try {
            for (String line:Files.readAllLines(Path.of("/proc/self/status"))) {
                if (line.startsWith("VmRSS:")) return Integer.parseInt(line.substring(6).trim().split("\\s+")[0])/1024d;
            }
        } catch (IOException ignored) {
            return -1;
        }
        return -1;
    }

    private void write(String name,String value) {
        try { Files.writeString(output.resolve(name),value); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    @Override public void close() { metrics.close(); }
}
