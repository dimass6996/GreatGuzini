package village.building.art;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import net.mgsx.gltf.scene3d.attributes.PBRTextureAttribute;
import village.building.core.BuildingStandard;
import village.building.core.BuildingCatalog;
import village.building.core.Construction.Blueprint;
import village.building.core.Construction.Bands;
import village.building.core.Construction.Paint;
import village.building.core.Construction.Wall;
import village.building.core.Construction.RoofForm;
import village.building.core.Construction.Roof;
import village.building.core.Construction.Slot;
import village.building.core.CoreGeometry.V;
import village.building.core.CoreGeometry.World;
import village.building.core.CoreSurfaces;
import village.building.core.CoreSurfaces.Face;
import village.render.Daylight;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import static village.building.art.CountrysideCatalog.RESOURCES;

/** Static visual skin of the constructive boundary. Dimensioned surface profiles stay in world metres. */
final class CountrysideSkin implements AutoCloseable {
    private static final long ATTRIBUTES = Usage.Position | Usage.Normal | Usage.TextureCoordinates;
    private static final VertexAttributes DETAIL_ATTRIBUTES = new VertexAttributes(VertexAttribute.Position(), VertexAttribute.Normal(),
        new VertexAttribute(Usage.Tangent,4,"a_tangent"), VertexAttribute.TexCoords(0), VertexAttribute.ColorUnpacked());
    private static final double EPS = 1e-6;
    private static final Profile LOG = new Profile(.25, new double[]{0,.10,.26,.56,.78,.92,1},
        new double[]{0,.018,.039,.049,.039,.019,0});
    private static final Profile PANEL = new Profile(.25, new double[]{0,.10,.26,.56,.78,.92,1},
        new double[]{0,.015,.022,.022,.022,.022,0});
    private static final Profile NONE = new Profile(.25,new double[]{0,1},new double[]{0,0});
    private static final Profile CORRUGATION = new Profile(.25,
        new double[]{0,.12,.19,.28,.62,.71,.78,1},new double[]{0,0,.013,.047,.047,.013,0,0});
    private static final Profile CLAY_ACROSS = new Profile(.375,
        new double[]{0,.07,.19,.39,.61,.80,.93,1},new double[]{0,.010,.023,.032,.032,.023,.010,0});
    private static final Profile CLAY_LAP = new Profile(.3125,
        new double[]{0,.075,.16,.28,.82,1},new double[]{0,.027,.025,.014,.006,0});
    private static final Profile PARAPET = new Profile(1.5,
        new double[]{0,.034,.07,.93,.966,1},new double[]{0,0,.010,.010,0,0});
    private static final Profile RIB = new Profile(.375, new double[]{0,.035,.064,.09,.125,1},
        new double[]{0,.027,.037,.027,0,0});
    private final Map<String,Texture> phaseTextures = new LinkedHashMap<>();
    private static final Profile SEAM = new Profile(.375, new double[]{0,.027,.039,.056,.075,.105,.15,1},
        new double[]{0,.007,.033,.052,.049,.008,0,0});
    private static final double[] RIDGE_STATIONS = {-.32,-.24,-.203,-.19,-.153,-.065,0,.065,.153,.19,.203,.24,.32};
    private final CountrysideFinishes finishes = new CountrysideFinishes();
    private CountrysideFinishes.Library library;
    private final Material technical = Daylight.matte("AAC0C3");
    private final Map<String, Material> palette = new LinkedHashMap<>();
    private final List<Model> meshes = new ArrayList<>();
    private int triangles;

    record Mesh(Model model, int triangles) {}
    record Appearance(CountrysideFinishes.Wood wood, String plaster, String roof, BuildingCatalog.Geometry geometry) {
        Profile wallProfile() {
            return switch (geometry) {
                case LOG -> LOG;
                case PANEL -> PANEL;
                default -> NONE;
            };
        }
        boolean timberSkin() { return geometry==BuildingCatalog.Geometry.LOG || geometry==BuildingCatalog.Geometry.PANEL; }
    }

    Appearance appearance(BuildingCatalog.Variant variant) {
        var source = library();
        if (variant == null) return new Appearance(source.defaultWood(),source.plaster(),source.roof(),BuildingCatalog.Geometry.LOG);
        var finish = variant.finish();
        var palette = source.palettes().get(finish.material());
        if (palette==null) throw new IllegalArgumentException("Unknown material set "+finish.material());
        return new Appearance(palette,finish.interior(),finish.roof(),finish.geometry());
    }

    CountrysideFinishes finishes() { return finishes; }

    CountrysideFinishes.Library library() {
        if (library == null) library = CountrysideFinishes.load();
        return library;
    }

    Mesh build(BuildingStandard standard, Blueprint plan, World world, boolean artistic, Set<String> nativeOwners) {
        return build(standard, plan, world, artistic, nativeOwners, null);
    }

    Mesh build(BuildingStandard standard, Blueprint plan, World world, boolean artistic, Set<String> nativeOwners,
               CountrysideFinishes.Wood variant) {
        var faces = CoreSurfaces.build(standard, plan, world).values().stream().flatMap(List::stream).toList();
        var exterior = faces.stream().filter(face -> face.slot() == Slot.EXTERIOR).toList();
        Function<String,Appearance> appearance = variant == null ? null
            : owner -> new Appearance(variant,library().plaster(),library().roof(),BuildingCatalog.Geometry.LOG);
        return buildTile(standard, plan, world, faces, exterior, artistic, nativeOwners, appearance, null);
    }

    Mesh buildTile(BuildingStandard standard, Blueprint plan, World world, List<Face> faces, List<Face> exterior,
                   boolean artistic, Set<String> nativeOwners, Function<String,Appearance> appearances, CoreSurfaces.Tile tile) {
        ModelBuilder model = new ModelBuilder();
        Map<Material, List<Surface>> batches = new LinkedHashMap<>();
        for (Face face : faces) {
            if (nativeOwners.contains(face.owner())) continue;
            if (appearances != null) detailAndGraphics(standard, plan, face, exterior, batches, appearances);
            else if (artistic) skin(plan, face, exterior, batches);
            else group(batches, technical, face.slot(), face.normal(), face.vertices());
        }
        if (appearances != null) cornerKeys(standard, plan, world, appearances, batches, tile,nativeOwners);
        triangles = 0;
        model.begin();
        for (var layer : batches.entrySet()) {
            MeshPartBuilder builder = null;
            for (Surface face : layer.getValue()) {
                V anchor = face.vertices().getFirst();
                for (int i = 1; i < face.vertices().size()-1; i++) {
                    V b = face.vertices().get(i), c = face.vertices().get(i+1);
                    if (areaSquared(anchor, b, c) <= EPS*EPS) continue;
                    if (builder == null || builder.lastIndex() >= 32768) builder = appearances == null
                        ? model.part(layer.getKey().id, GL20.GL_TRIANGLES, ATTRIBUTES, layer.getKey())
                        : model.part(layer.getKey().id, GL20.GL_TRIANGLES, DETAIL_ATTRIBUTES, layer.getKey());
                    if (appearances == null) builder.triangle(vertex(face, anchor), vertex(face, b), vertex(face, c));
                    else builder.triangle(builder.vertex(detailVertex(face, anchor)), builder.vertex(detailVertex(face, b)),
                        builder.vertex(detailVertex(face, c)));
                    triangles++;
                }
            }
        }
        Model result = model.end();
        meshes.add(result);
        return new Mesh(result, triangles);
    }

    private void skin(Blueprint blueprint, Face face, List<Face> exterior, Map<Material, List<Surface>> batches) {
        Slot slot = face.slot();
        boolean roofEnd = slot == Slot.END && blueprint.get(face.owner(), Roof.class) != null;
        Paint paint = blueprint.paint().get(face.owner() + ":" + slot);
        Texture wood = phaseTextures.computeIfAbsent("timber",CountrysideSkin::texture);
        Texture boards = phaseTextures.computeIfAbsent("boards",CountrysideSkin::texture);
        Texture stones = phaseTextures.computeIfAbsent("stone",CountrysideSkin::texture);
        Material material = switch (slot) {
            case EXTERIOR -> finish(paint == null ? "E0AF7D" : paint.rgb(), wood);
            case INTERIOR -> finish("E8D0AE", null);
            case CEILING -> finish("E2C398", boards);
            case FLOOR -> finish("C1996C", boards);
            case FOUNDATION -> finish("A29E8F", stones);
            case ROOF -> finish("A36350", null);
            case END -> finish(roofEnd ? "BE8A5E" : "A87B55", wood);
            case REVEAL -> finish("A47B56", wood);
            default -> finish("88654A", wood);
        };
        if (slot == Slot.EXTERIOR && Math.abs(face.normal().y()) < EPS) {
            profiled(face, LOG, Axis.Y, face.normal(), material, batches);
            endGrain(face, exterior, finish("BA8C64", wood), batches);
        } else if (slot == Slot.ROOF) {
            Roof roof = blueprint.get(face.owner(), Roof.class);
            Axis across = roof.uphill().x == 0 ? Axis.X : Axis.Z;
            profiled(face, RIB, across, new V(0, 1, 0), material, batches);
        } else if (roofEnd) {
            fascia(face, material, batches);
        } else {
            group(batches, material, slot, face.normal(), face.vertices());
        }
    }

    private void detailAndGraphics(BuildingStandard standard, Blueprint plan, Face face, List<Face> exterior,
            Map<Material,List<Surface>> batches, Function<String,Appearance> appearances) {
        List<Bands> bands = face.slot()==Slot.EXTERIOR ? plan.graphics().stream()
            .filter(b->acceptsBands(standard,face,b)).toList() : List.of();
        if (bands.isEmpty()) {
            detail(standard,plan,face,exterior,batches,appearances);
            return;
        }
        var surfaces=new LinkedHashMap<Material,List<Surface>>();
        detail(standard,plan,face,exterior,surfaces,appearances);
        for (Bands band : bands) surfaces=paintBands(plan,band,surfaces);
        surfaces.forEach((material,patches)->batches.computeIfAbsent(material,id->new ArrayList<>()).addAll(patches));
    }

    private void detail(BuildingStandard standard, Blueprint blueprint, Face face, List<Face> exterior,
                        Map<Material, List<Surface>> batches, Function<String,Appearance> appearances) {
        Appearance appearance = appearances.apply(face.owner());
        var variant = appearance.wood();
        Slot slot = face.slot();
        Roof roof = blueprint.get(face.owner(), Roof.class);
        Paint paint = blueprint.paint().get(face.owner() + ":" + slot);
        String tint = switch (slot) {
            case EXTERIOR -> variant.timber();
            case INTERIOR -> appearance.plaster();
            case CEILING -> variant.ceiling();
            case FLOOR -> variant.deck();
            case FOUNDATION -> variant.foundation();
            case ROOF -> appearance.roof();
            case END -> roof == null ? variant.end() : variant.trim();
            case REVEAL -> variant.frame();
            case GLASS -> "a1b9ad";
            default -> variant.end();
        };
        var surface = surfaceFor(appearance,slot,blueprint.elements().get(face.owner()));
        Material mat = finishes.get(paint == null ? tint : paint.rgb(), surface);
        if (slot == Slot.EXTERIOR && Math.abs(face.normal().y()) < EPS) {
            if (appearance.timberSkin()) {
                var profile = appearance.wallProfile();
                profiled(face, profile, Axis.Y, face.normal(), mat, batches);
                endGrain(face, exterior, finishes.get(variant.end(), CountrysideFinishes.Surface.TIMBER), batches, profile,
                    owner -> appearances.apply(owner).wallProfile());
            } else if (appearance.geometry()==BuildingCatalog.Geometry.CORRUGATED) {
                corrugated(face,mat,batches);
            } else {
                var grout=finishes.get(variant.mortar(),CountrysideFinishes.Surface.CONCRETE);
                boolean brick=appearance.geometry()==BuildingCatalog.Geometry.BRICK;
                boolean hearth=variant.id().equals("brick-collection.terracotta");
                laidCladding(face,mat,grout,brick,hearth,batches);
            }
        } else if (slot == Slot.ROOF) {
            if (appearance.timberSkin()) detailedRoof(standard, roof, face, mat, batches);
            else coatedRoof(standard,roof,face,mat,appearance.geometry(),batches);
        } else if (roof != null && slot == Slot.END) {
            var roofFinish=finishes.get(appearance.roof(),surfaceFor(appearance,Slot.ROOF,roof));
            if (appearance.timberSkin()) {
                detailedFascia(face, mat, batches);
                closeRoofEdge(standard, roof, face, roofFinish, batches);
            } else {
                fascia(face,new double[]{0,.13,.22,.80,.92,1},new double[]{0,.020,.034,.034,.023,0},
                    new Material[]{roofFinish,mat,mat,roofFinish,roofFinish},batches);
                coatRoofEnd(standard,roof,face,roofFinish,appearance.geometry(),batches);
            }
        } else if (slot == Slot.INTERIOR && blueprint.get(face.owner(), Wall.class) != null) {
            Wall wall = blueprint.get(face.owner(), Wall.class);
            double base = standard.y(blueprint.elevationMm(), wall.level()) + wall.base();
            var trimSurface=appearance.timberSkin()?CountrysideFinishes.Surface.TIMBER:CountrysideFinishes.Surface.CONCRETE;
            interiorBaseboard(face, base, mat, finishes.get(variant.trim(),trimSurface), batches);
        } else {
            group(batches, mat, slot, face.normal(), face.vertices());
        }
    }

    private static CountrysideFinishes.Surface surfaceFor(Appearance art,Slot slot,
                                                          village.building.core.Construction.Element element) {
        if (slot==Slot.GLASS) return CountrysideFinishes.Surface.PLAIN;
        if (slot==Slot.INTERIOR) return CountrysideFinishes.Surface.PLASTER;
        if (art.timberSkin()) return switch(slot) {
            case FLOOR,CEILING -> CountrysideFinishes.Surface.BOARDS;
            case FOUNDATION -> CountrysideFinishes.Surface.STONE;
            case ROOF -> CountrysideFinishes.Surface.METAL;
            default -> CountrysideFinishes.Surface.TIMBER;
        };
        if (slot==Slot.ROOF) return switch(art.geometry()) {
            case BRICK -> CountrysideFinishes.Surface.CLAY;
            case MODERN -> element instanceof Roof r && r.form()==RoofForm.FLAT
                ? CountrysideFinishes.Surface.CONCRETE : CountrysideFinishes.Surface.STEEL;
            default -> CountrysideFinishes.Surface.STEEL;
        };
        if (slot==Slot.FOUNDATION) return art.geometry()==BuildingCatalog.Geometry.BRICK
            ? CountrysideFinishes.Surface.STONE : CountrysideFinishes.Surface.CONCRETE;
        if (art.geometry()==BuildingCatalog.Geometry.CORRUGATED && (slot==Slot.EXTERIOR || element instanceof village.building.core.Construction.Rail
                || slot==Slot.STRUCTURE)) return CountrysideFinishes.Surface.STEEL;
        if (slot==Slot.EXTERIOR && art.geometry()==BuildingCatalog.Geometry.BRICK) return CountrysideFinishes.Surface.BRICK;
        if (slot==Slot.FLOOR && (art.geometry()==BuildingCatalog.Geometry.BRICK || art.geometry()==BuildingCatalog.Geometry.MODERN))
            return CountrysideFinishes.Surface.PORCELAIN;
        return CountrysideFinishes.Surface.CONCRETE;
    }

    private static boolean acceptsBands(BuildingStandard s,Face face,Bands band) {
        V normal=face.normal(),p=face.vertices().getFirst();
        return band.side()*(band.xAxis()?normal.z():normal.x())>.999
            && Math.abs((band.xAxis()?p.z():p.x())-s.m(band.planeTick())-band.side()*s.halfWall(true))<.003;
    }

    private LinkedHashMap<Material,List<Surface>> paintBands(Blueprint plan,Bands band,Map<Material,List<Surface>> surfaces) {
        var result=new LinkedHashMap<Material,List<Surface>>();
        var ink=finishes.get(band.rgb(),CountrysideFinishes.Surface.PLAIN);
        double angle=Math.toRadians(band.angleDegrees());
        java.util.function.ToDoubleFunction<V> distance=p->
            (band.xAxis()?p.x():p.z())*Math.cos(angle)-(p.y()-plan.elevationMm()/1000.0)*Math.sin(angle)-band.phaseMm()/1000.0;
        for(var layer:surfaces.entrySet()) for(Surface patch:layer.getValue()) {
            if (patch.slot()!=Slot.EXTERIOR) {
                result.computeIfAbsent(layer.getKey(),id->new ArrayList<>()).add(patch);
                continue;
            }
            List<V> tail=patch.vertices();
            for(int i=0;i<band.count();i++) {
                double low=i*band.periodMm()/1000.0, high=low+band.widthMm()/1000.0;
                addPatch(result,layer.getKey(),patch,clipAt(tail,distance,low,false));
                tail=clipAt(tail,distance,low,true);
                addPatch(result,ink,patch,clipAt(tail,distance,high,false));
                tail=clipAt(tail,distance,high,true);
            }
            addPatch(result,layer.getKey(),patch,tail);
        }
        return result;
    }

    private static void addPatch(Map<Material,List<Surface>> batches, Material mat, Surface source, List<V> points) {
        if (points.size()<3) return;
        batches.computeIfAbsent(mat,id->new ArrayList<>()).add(new Surface(source.slot(),source.normal(),points,
            source.logUv(),source.tone()));
    }

    private static void laidCladding(Face face, Material cover, Material grout, boolean brick,boolean hearth,
                                    Map<Material,List<Surface>> batches) {
        groupArt(batches,grout,Slot.EXTERIOR,face.normal(),face.vertices(),1);
        Axis horizontal=face.normal().z()!=0?Axis.X:Axis.Z;
        double w=hearth?.30:brick?.375:1.5, h=hearth?.15:brick?.1875:.75;
        double gap=hearth?.006:brick?.009:.011, bevel=brick?.010:.022, lift=hearth?.012:brick?.025:.031;
        double u0=face.vertices().stream().mapToDouble(horizontal::at).min().orElseThrow();
        double u1=face.vertices().stream().mapToDouble(horizontal::at).max().orElseThrow();
        double v0=face.vertices().stream().mapToDouble(V::y).min().orElseThrow();
        double v1=face.vertices().stream().mapToDouble(V::y).max().orElseThrow();
        for(int row=(int)Math.floor(v0/h);row*h<v1-EPS;row++) {
            double stagger=brick && (row&1)!=0?w*.5:0;
            double low=row*h+gap,high=(row+1)*h-gap;
            if(high<v0 || low>v1) continue;
            List<V> course=clip(clip(face.vertices(),Axis.Y,low,true),Axis.Y,high,false);
            if(course.size()<3) continue;
            for(int column=(int)Math.floor((u0-stagger)/w);column*w+stagger<u1-EPS;column++) {
                double left=column*w+stagger+gap,right=left+w-2*gap;
                double[] us={left,left+bevel,right-bevel,right};
                double[] ys={low,low+bevel,high-bevel,high};
                float tone=(float)(brick?.936+.061*Math.sin(row*1.35+column*2.08):.978+.022*Math.sin(row*2+column));
                for(int y=0;y<3;y++) for(int x=0;x<3;x++) {
                    List<V> polygon=clip(clip(clip(clip(course,horizontal,us[x],true),horizontal,us[x+1],false),
                        Axis.Y,ys[y],true),Axis.Y,ys[y+1],false);
                    if(polygon.size()<3) continue;
                    var shaped=polygon.stream().map(p -> {
                        double u=horizontal.at(p);
                        double depth=Math.min(Math.min(u-left,right-u),Math.min(p.y()-low,high-p.y()));
                        return offset(p,face.normal(),(.0008+lift*Math.clamp(depth/bevel,0,1)));
                    }).toList();
                    addTriangles(batches,cover,Slot.EXTERIOR,face.normal(),shaped,tone);
                }
            }
        }
    }

    private static void corrugated(Face face,Material metal,Map<Material,List<Surface>> batches) {
        Axis across=face.normal().z()!=0?Axis.X:Axis.Z;
        var rods=new LinkedHashMap<Material,List<Surface>>();
        profiled(face,CORRUGATION,across,face.normal(),metal,rods);
        rods.values().forEach(patches -> patches.forEach(p -> groupArt(batches,metal,p.slot(),p.normal(),p.vertices(),1)));
        for(int i=0;i<face.vertices().size();i++) {
            V a=face.vertices().get(i),b=face.vertices().get((i+1)%face.vertices().size());
            V edge=diff(b,a);
            if(lengthSquared(edge)<EPS) continue;
            V outward=unit(cross(edge,face.normal()));
            var cuts=new TreeSet<Double>();
            cuts.add(0.0);cuts.add(1.0);
            recordBreaks(cuts,a,edge,across,profileCuts(List.of(a,b),across,CORRUGATION));
            double previous=0;
            for(double end:cuts.tailSet(0.0,false)) {
                V p=offset(a,edge,previous),q=offset(a,edge,end);
                groupArt(batches,metal,Slot.END,outward,List.of(p,q,
                    offset(q,face.normal(),CORRUGATION.at(across.at(q))),offset(p,face.normal(),CORRUGATION.at(across.at(p)))),1);
                previous=end;
            }
        }
    }

    private static void addTriangles(Map<Material,List<Surface>> batches,Material material,Slot slot,V base,List<V> polygon,float tone) {
        V a=polygon.getFirst();
        for(int i=1;i<polygon.size()-1;i++) {
            V b=polygon.get(i),c=polygon.get(i+1);
            if(areaSquared(a,b,c)<=EPS*EPS) continue;
            V normal=unit(cross(diff(b,a),diff(c,a)));
            groupArt(batches,material,slot,dot(normal,base)>0?normal:base,List.of(a,b,c),tone);
        }
    }

    private static void interiorBaseboard(Face face, double base, Material plaster, Material timber,
                                          Map<Material, List<Surface>> batches) {
        double top = base + .105;
        group(batches, plaster, Slot.INTERIOR, face.normal(), clip(face.vertices(), Axis.Y, top, true));
        List<V> skirt = clip(face.vertices(), Axis.Y, top, false);
        if (skirt.isEmpty()) return;
        // A small bevel rolls down to the original wall plane, where the plaster begins.
        double bevel = top-.018;
        for (boolean upper : new boolean[]{false,true}) {
            List<V> strip = clip(skirt, Axis.Y, bevel, upper);
            group(batches, timber, Slot.END, upper ? unit(new V(face.normal().x(), .85, face.normal().z())) : face.normal(),
                strip.stream().map(p -> offset(p, face.normal(), .015*Math.clamp((top-p.y())/(top-bevel), 0, 1))).toList());
        }
    }

    private static Profile coatAcross(BuildingCatalog.Geometry kind) {
        return switch(kind) {
            case BRICK -> CLAY_ACROSS;
            case MODERN -> PARAPET;
            default -> CORRUGATION;
        };
    }

    private static Profile coatLap(BuildingCatalog.Geometry kind) {
        return kind==BuildingCatalog.Geometry.BRICK?CLAY_LAP:NONE;
    }

    private static double coatRelief(BuildingCatalog.Geometry kind,Roof roof,double crest,V at) {
        Axis pitch=pitchAxis(roof),across=pitch==Axis.X?Axis.Z:Axis.X;
        double relief=coatAcross(kind).at(across.at(at))+coatLap(kind).at(pitch.at(at));
        if(roof.form()==RoofForm.FLAT) return relief*.35;
        if(roof.form()==RoofForm.GABLE) {
            double gap=Math.abs(pitch.at(at)-crest);
            if(gap<.24) return relief*Math.clamp((gap-.12)/.12,0,1)+.077*Math.max(0,1-gap/.24);
        }
        return relief;
    }

    private static void coatedRoof(BuildingStandard standard,Roof roof,Face face,Material finish,
                                    BuildingCatalog.Geometry kind,Map<Material,List<Surface>> batches) {
        Axis pitch=pitchAxis(roof),across=pitch==Axis.X?Axis.Z:Axis.X;
        double crest=roofCenter(standard,roof);
        var columns=profileCuts(face.vertices(),across,coatAcross(kind));
        TreeSet<Double> rows;
        if (kind==BuildingCatalog.Geometry.BRICK) rows=profileCuts(face.vertices(),pitch,coatLap(kind));
        else {
            rows=new TreeSet<>();
            for(V point:face.vertices()) rows.add(pitch.at(point));
        }
        if(roof.form()==RoofForm.GABLE) {
            double low=rows.first(),high=rows.last();
            for(double d:new double[]{-.24,-.12,0,.12,.24}) if(crest+d>low && crest+d<high) rows.add(crest+d);
        }
        double x0=columns.first();
        for(double x1:columns.tailSet(x0,false)) {
            var strip=clip(clip(face.vertices(),across,x0,true),across,x1,false);
            double y0=rows.first();
            for(double y1:rows.tailSet(y0,false)) {
                var chip=clip(clip(strip,pitch,y0,true),pitch,y1,false);
                if(chip.size()>=3) addTriangles(batches,finish,Slot.ROOF,face.normal(),
                    chip.stream().map(p->offset(p,new V(0,1,0),coatRelief(kind,roof,crest,p))).toList(),1);
                y0=y1;
            }
            x0=x1;
        }
    }

    private static void coatRoofEnd(BuildingStandard standard,Roof roof,Face face,Material finish,
                                    BuildingCatalog.Geometry kind,Map<Material,List<Surface>> batches) {
        V a=face.vertices().get(2),b=face.vertices().get(3),edge=diff(b,a);
        Axis pitch=pitchAxis(roof),across=pitch==Axis.X?Axis.Z:Axis.X;
        var cuts=new TreeSet<Double>();
        cuts.add(0.0);cuts.add(1.0);
        recordBreaks(cuts,a,edge,across,profileCuts(List.of(a,b),across,coatAcross(kind)));
        if(kind==BuildingCatalog.Geometry.BRICK)
            recordBreaks(cuts,a,edge,pitch,profileCuts(List.of(a,b),pitch,coatLap(kind)));
        double crest=roofCenter(standard,roof);
        if(roof.form()==RoofForm.GABLE)
            recordBreaks(cuts,a,edge,pitch,List.of(crest-.24,crest-.12,crest,crest+.12,crest+.24));
        double earlier=0;
        for(double next:cuts.tailSet(0.0,false)) {
            V p=offset(a,edge,earlier),q=offset(a,edge,next);
            groupArt(batches,finish,Slot.END,face.normal(),List.of(q,p,
                offset(p,new V(0,1,0),coatRelief(kind,roof,crest,p)),
                offset(q,new V(0,1,0),coatRelief(kind,roof,crest,q))),1);
            earlier=next;
        }
    }

    private static void recordBreaks(TreeSet<Double> cuts,V a,V edge,Axis axis,Iterable<Double> values) {
        if(Math.abs(axis.at(edge))<=EPS) return;
        for(double value:values) {
            double f=(value-axis.at(a))/axis.at(edge);
            if(f>EPS && f<1-EPS) cuts.add(f);
        }
    }

    private void detailedRoof(BuildingStandard standard, Roof roof, Face face, Material metal,
                              Map<Material, List<Surface>> batches) {
        Axis pitch = pitchAxis(roof), across = pitch == Axis.Z ? Axis.X : Axis.Z;
        double crest = roofCenter(standard, roof);
        var contour = new TreeSet<>(profileCuts(face.vertices(), across, SEAM));
        double left = contour.first();
        for (double right : contour.tailSet(left, false)) {
            List<V> panel = clip(clip(face.vertices(), across, left, true), across, right, false);
            if (roof.form() != RoofForm.GABLE) roofPolygon(panel, roof, crest, metal, batches, face.normal());
            else for (List<V> segment : ridgeSegments(panel, pitch, crest)) {
                if (segment.size() < 3) continue;
                double center = segment.stream().mapToDouble(pitch::at).average().orElseThrow()-crest;
                Material finish = Math.abs(center) <= .19
                    ? finishes.get("966153", CountrysideFinishes.Surface.METAL) : metal;
                roofPolygon(segment, roof, crest, finish, batches, face.normal());
            }
            left = right;
        }
    }

    private static List<List<V>> ridgeSegments(List<V> polygon, Axis pitch, double crest) {
        List<List<V>> result = new ArrayList<>();
        double before = Double.NEGATIVE_INFINITY;
        for (double station : RIDGE_STATIONS) {
            double at = crest + station;
            result.add(clip(clip(polygon,pitch,before,true),pitch,at,false));
            before = at;
        }
        result.add(clip(polygon,pitch,before,true));
        return result;
    }

    private static void roofPolygon(List<V> polygon, Roof roof, double crest, Material material,
                                    Map<Material, List<Surface>> batches, V normal) {
        if (polygon.size() < 3) return;
        List<V> top = polygon.stream().map(p -> offset(p, new V(0,1,0), roofRelief(roof, crest, p))).toList();
        V a = top.getFirst();
        for (int i = 1; i < top.size()-1; i++) {
            V b = top.get(i), c = top.get(i+1);
            if (areaSquared(a,b,c) <= EPS*EPS) continue;
            V effective = unit(cross(diff(b,a),diff(c,a)));
            group(batches, material, Slot.ROOF, dot(effective,normal) > 0 ? effective : normal, List.of(a,b,c));
        }
    }

    /** A saddle joint adds alternating boxed end grain only at an occupied convex grid node. */
    private void cornerKeys(BuildingStandard standard, Blueprint plan, World world, Function<String,Appearance> appearances,
                            Map<Material, List<Surface>> batches, CoreSurfaces.Tile tile,Set<String> nativeOwners) {
        var walls = plan.all(Wall.class).stream().filter(w->w.exterior() && !nativeOwners.contains(w.id())).toList();
        for (Wall x : walls) {
            if (!x.edge().alongX()) continue;
            for (Wall z : walls) {
                if (z.edge().alongX() || x.level() != z.level()) continue;
                var node = new village.building.core.Construction.Grid(z.edge().a().x(), x.edge().a().z());
                int sx = node.equals(x.edge().a()) ? 1 : node.equals(x.edge().b()) ? -1 : 0;
                int sz = node.equals(z.edge().a()) ? 1 : node.equals(z.edge().b()) ? -1 : 0;
                if (sx == 0 || sz == 0 || !convexCorner(world, x.level(),node,sx,sz)) continue;
                Appearance xArt=appearances.apply(x.id()), zArt=appearances.apply(z.id());
                if (xArt.geometry()!=BuildingCatalog.Geometry.LOG || zArt.geometry()!=BuildingCatalog.Geometry.LOG) continue;
                double xAt = standard.m(node.x()), zAt = standard.m(node.z());
                if (tile != null && (tile.x() != tileCoord(xAt) || tile.z() != tileCoord(zAt))) continue;
                double floor = standard.y(plan.elevationMm(),x.level());
                double start = floor+Math.max(x.base(),z.base()), endHeight = floor+Math.min(x.top(standard),z.top(standard));
                for (int course = (int)Math.ceil(start/.25-EPS); course*.25+.25 <= endHeight+EPS; course++) {
                    if (tile != null && tile.y() != tileCoord(course*.25)) continue;
                    boolean alongX = (course & 1) == 0;
                    var wood=(alongX?xArt:zArt).wood();
                    Material grain=finishes.get(wood.timber(),CountrysideFinishes.Surface.TIMBER);
                    Material end=finishes.get(wood.trim(),CountrysideFinishes.Surface.TIMBER);
                    keyMesh(alongX, xAt, zAt, sx, sz, course*.25, standard.halfWall(true), grain, end, batches);
                }
            }
        }
    }

    private static int tileCoord(double position) { return (int)Math.floor(position/CoreSurfaces.CHUNK); }

    private static boolean convexCorner(World world, int level, village.building.core.Construction.Grid node, int x, int z) {
        var floor = world.floors().getOrDefault(level,Map.of());
        for (int dx : new int[]{-1,1}) for (int dz : new int[]{-1,1}) {
            var deck = floor.get(node.add(Math.min(0,dx),Math.min(0,dz)));
            boolean inside = deck != null && deck.use() == village.building.core.Construction.DeckUse.ROOM;
            if (inside != (dx == x && dz == z)) return false;
        }
        return true;
    }

    private static void keyMesh(boolean alongX, double x, double z, int sx, int sz, double y, double half,
                                Material grain, Material end, Map<Material, List<Surface>> batches) {
        // Eight sides cut the shoulders. The front is pulled in slightly at its end to expose the arris.
        double[] height = {.020,.032,.066,.175,.217,.230,.217,.032};
        double[] width = {-.133,-.177,-.201,-.201,-.169,-.115,.005,.005};
        List<V> face = new ArrayList<>(), heel = new ArrayList<>();
        for (int i = 0; i < height.length; i++) {
            double length = half+.068;
            V p = alongX ? new V(x-sx*length,y+height[i],z+sz*width[i])
                         : new V(x+sx*width[i],y+height[i],z-sz*length);
            face.add(p);
            heel.add(offset(p, alongX ? new V(sx,0,0) : new V(0,0,sz), .30));
        }
        V outward = alongX ? new V(-sx,0,0) : new V(0,0,-sz);
        addOriented(batches,end,Slot.END,outward,face);
        for (int i = 0; i < face.size(); i++) {
            int j = (i+1)%face.size();
            V side = unit(cross(diff(face.get(j),face.get(i)),diff(heel.get(i),face.get(i))));
            V center = new V(x,y+.125,z);
            if (dot(side,diff(face.get(i),center)) < 0) side = offset(new V(0,0,0),side,-1);
            addOriented(batches,grain,Slot.END,side,List.of(face.get(i),face.get(j),heel.get(j),heel.get(i)));
        }
    }

    private static void addOriented(Map<Material, List<Surface>> batches, Material mat, Slot slot, V n, List<V> points) {
        V a = points.getFirst();
        if (dot(cross(diff(points.get(1),a),diff(points.get(2),a)),n) < 0) points = points.reversed();
        group(batches,mat,slot,n,points);
    }

    private static double roofRelief(Roof roof, double crest, V p) {
        Axis pitch = pitchAxis(roof);
        double seam = SEAM.at((pitch == Axis.Z ? Axis.X : Axis.Z).at(p));
        if (roof.form() != RoofForm.GABLE) return seam * (roof.form() == RoofForm.FLAT ? .52 : 1);
        double d = Math.abs(pitch.at(p)-crest);
        if (d >= .32) return seam;
        if (d >= .24) return seam*(d-.24)/.08;
        if (d >= .203) return 0;
        if (d >= .19) return (.203-d)*3.9;
        if (d >= .153) return .0507+(.19-d)*.37;
        if (d >= .065) return .0644+(.153-d)*.21;
        return .0829+(.065-d)*.145;
    }

    private static Axis pitchAxis(Roof roof) { return roof.uphill().x == 0 ? Axis.Z : Axis.X; }

    private static double roofCenter(BuildingStandard standard, Roof roof) {
        var area = roof.area();
        return standard.m(pitchAxis(roof) == Axis.Z ? area.z() + area.south() : area.x() + area.east())*.5;
    }

    private void detailedFascia(Face face, Material sapwood, Map<Material, List<Surface>> batches) {
        Material shadowEdge = finishes.get("674636", CountrysideFinishes.Surface.TIMBER);
        Material drip = finishes.get("754c40", CountrysideFinishes.Surface.METAL);
        fascia(face, new double[]{0,.09,.19,.33,.79,.90,1}, new double[]{0,.016,.027,.024,.024,.015,0},
            new Material[]{shadowEdge,sapwood,shadowEdge,sapwood,sapwood,drip}, batches);
    }

    private static void closeRoofEdge(BuildingStandard standard, Roof roof, Face face, Material metal,
                                      Map<Material, List<Surface>> batches) {
        V a = face.vertices().get(2), b = face.vertices().get(3);
        V along = diff(b,a);
        Axis pitch = pitchAxis(roof), across = pitch == Axis.X ? Axis.Z : Axis.X;
        var breaks = new TreeSet<Double>();
        breaks.add(0.0);
        breaks.add(1.0);
        if (Math.abs(across.at(along)) > EPS) {
            for (double cut : profileCuts(List.of(a,b), across, SEAM)) {
                double position = (cut-across.at(a))/across.at(along);
                if (position > EPS && position < 1-EPS) breaks.add(position);
            }
        }
        double center = roofCenter(standard, roof);
        if (roof.form() == RoofForm.GABLE && Math.abs(pitch.at(along)) > EPS) {
            for (double station : RIDGE_STATIONS) {
                double position = (center+station-pitch.at(a))/pitch.at(along);
                if (position > EPS && position < 1-EPS) breaks.add(position);
            }
        }
        double before = 0;
        for (double after : breaks.tailSet(0.0,false)) {
            V p = offset(a,along,before), q = offset(a,along,after);
            V highP = offset(p,new V(0,1,0),roofRelief(roof,center,p)), highQ = offset(q,new V(0,1,0),roofRelief(roof,center,q));
            group(batches, metal, Slot.END, face.normal(), List.of(q,p,highP,highQ));
            before = after;
        }
    }

    private void fascia(Face face, Material woodTrim, Map<Material, List<Surface>> batches) {
        fascia(face, new double[]{0,.13,.80,1}, new double[]{0,.013,.013,0},
            new Material[]{woodTrim,woodTrim,finish("694535",null)}, batches);
    }

    private static void fascia(Face face, double[] landing, double[] relief, Material[] finishes,
                                Map<Material, List<Surface>> batches) {
        V left = face.vertices().get(0), right = face.vertices().get(1);
        V normal = face.normal();
        double bodyHeight = face.vertices().get(3).y()-left.y();
        for (int i = 0; i < finishes.length; i++) {
            V low = new V(normal.x()*relief[i], bodyHeight*landing[i], normal.z()*relief[i]);
            V high = new V(normal.x()*relief[i+1], bodyHeight*landing[i+1], normal.z()*relief[i+1]);
            V n = unit(cross(new V(right.x()-left.x(), right.y()-left.y(), right.z()-left.z()),
                new V(high.x()-low.x(),high.y()-low.y(),high.z()-low.z())));
            group(batches, finishes[i], Slot.END, n, List.of(offset(left,low,1), offset(right,low,1),
                offset(right,high,1), offset(left,high,1)));
        }
    }

    /** Close the exposed sides of the timber profile at openings and cut ends. */
    private static void endGrain(Face face, List<Face> exterior, Material material,
                                 Map<Material, List<Surface>> batches) {
        endGrain(face,exterior,material,batches,LOG,owner -> LOG);
    }

    private static void endGrain(Face face, List<Face> exterior, Material material,
                                 Map<Material, List<Surface>> batches, Profile profile, Function<String,Profile> profiles) {
        List<V> polygon = face.vertices();
        for (int i = 0; i < polygon.size(); i++) {
            V a = polygon.get(i), b = polygon.get((i+1) % polygon.size());
            if (areaSquared(a, b, offset(a, face.normal(), 1)) <= EPS*EPS) continue;
            V tangent = new V(b.x()-a.x(), b.y()-a.y(), b.z()-a.z());
            V edgeNormal = unit(cross(tangent, face.normal()));
            // The neighboring boundary can be split into several smaller faces with different owners.
            var breaks = new TreeSet<Double>();
            breaks.add(0.0);
            breaks.add(1.0);
            for (Face other : exterior) {
                if (other == face || !other.normal().equals(face.normal())) continue;
                for (V p : other.vertices()) {
                    V d = new V(p.x()-a.x(), p.y()-a.y(), p.z()-a.z());
                    if (lengthSquared(cross(tangent,d)) > EPS*EPS) continue;
                    double f = dot(tangent,d)/lengthSquared(tangent);
                    if (f > EPS && f < 1-EPS) breaks.add(f);
                }
            }
            double min = Math.min(a.y(), b.y()), max = Math.max(a.y(), b.y());
            for (int course = (int)Math.floor(min/profile.pitch()); course <= Math.floor(max/profile.pitch()); course++) {
                for (double station : profile.stations()) {
                    double y = (course+station)*profile.pitch();
                    if (y > min+EPS && y < max-EPS) breaks.add((y-a.y())/(b.y()-a.y()));
                }
            }
            double last = 0;
            for (double next : breaks.tailSet(0.0, false)) {
                if (next-last > EPS) {
                    V start = offset(a, tangent, last), end = offset(a, tangent, next);
                    V probe = offset(offset(a, tangent, (last+next)/2), edgeNormal, .0001);
                    Face neighbor = exterior.stream().filter(other -> other != face
                        && other.normal().equals(face.normal()) && contains(other, probe)).findFirst().orElse(null);
                    Profile adjacent = neighbor==null ? null : profiles.apply(neighbor.owner());
                    double startDepth=profile.at(start.y()), endDepth=profile.at(end.y());
                    double startTouch=adjacent==null ? 0 : Math.min(startDepth,adjacent.at(start.y()));
                    double endTouch=adjacent==null ? 0 : Math.min(endDepth,adjacent.at(end.y()));
                    if (startDepth-startTouch > EPS || endDepth-endTouch > EPS) {
                        group(batches, material, Slot.END, edgeNormal, List.of(
                            offset(start,face.normal(),startTouch),offset(end,face.normal(),endTouch),
                            offset(end,face.normal(),endDepth),offset(start,face.normal(),startDepth)));
                    }
                }
                last = next;
            }
        }
    }

    private static boolean contains(Face face, V point) {
        List<V> polygon = face.vertices();
        V a = polygon.getFirst();
        if (Math.abs(dot(face.normal(), new V(point.x()-a.x(),point.y()-a.y(),point.z()-a.z()))) > EPS) return false;
        for (int i = 0; i < polygon.size(); i++) {
            a = polygon.get(i);
            V b = polygon.get((i+1) % polygon.size());
            var edge = new V(b.x()-a.x(),b.y()-a.y(),b.z()-a.z());
            if (dot(cross(edge,new V(point.x()-a.x(),point.y()-a.y(),point.z()-a.z())),face.normal()) < -EPS) return false;
        }
        return true;
    }

    private static V cross(V a, V b) {
        return new V(a.y()*b.z()-a.z()*b.y(), a.z()*b.x()-a.x()*b.z(), a.x()*b.y()-a.y()*b.x());
    }

    private static double dot(V a, V b) { return a.x()*b.x()+a.y()*b.y()+a.z()*b.z(); }

    private static void profiled(Face face, Profile profile, Axis axis, V out, Material material,
                                 Map<Material, List<Surface>> batches) {
        var ticks = profileCuts(face.vertices(), axis, profile);
        double begin = ticks.first();
        for (double end : ticks.tailSet(begin, false)) {
            if (end-begin > EPS) {
                List<V> cut = clip(clip(face.vertices(), axis, begin, true), axis, end, false);
                if (cut.size() >= 3) {
                    double change = (profile.at(end) - profile.at(begin))/(end-begin);
                    V n = face.normal();
                    double projection = n.x()*out.x() + n.y()*out.y() + n.z()*out.z();
                    V normal = unit(new V(n.x()-axis.x*projection*change,n.y()-axis.y*projection*change,n.z()-axis.z*projection*change));
                    group(batches, material, face.slot(), normal, cut.stream().map(p -> offset(p, out, profile.at(axis.at(p)))).toList());
                }
            }
            begin = end;
        }
    }

    private static TreeSet<Double> profileCuts(List<V> vertices, Axis axis, Profile profile) {
        var ticks = new TreeSet<Double>();
        double lo = vertices.stream().mapToDouble(axis::at).min().orElseThrow();
        double hi = vertices.stream().mapToDouble(axis::at).max().orElseThrow();
        ticks.add(lo);
        ticks.add(hi);
        for (int i = (int) Math.floor(lo/profile.pitch()); i <= Math.floor(hi/profile.pitch()); i++) {
            for (double fraction : profile.stations()) {
                double position = (i+fraction)*profile.pitch();
                if (position > lo+EPS && position < hi-EPS) ticks.add(position);
            }
        }
        return ticks;
    }

    private static List<V> clip(List<V> polygon, Axis axis, double limit, boolean keepAbove) {
        return clipAt(polygon,axis::at,limit,keepAbove);
    }

    private static List<V> clipAt(List<V> polygon,java.util.function.ToDoubleFunction<V> coordinate,double limit,boolean keepAbove) {
        if (polygon.isEmpty()) return polygon;
        List<V> output = new ArrayList<>();
        V last = polygon.getLast();
        double a = coordinate.applyAsDouble(last)-limit;
        for (V next : polygon) {
            double b = coordinate.applyAsDouble(next)-limit;
            boolean firstInside = keepAbove ? a >= -EPS : a <= EPS;
            boolean secondInside = keepAbove ? b >= -EPS : b <= EPS;
            if (firstInside != secondInside) output.add(offset(last,
                new V(next.x()-last.x(), next.y()-last.y(), next.z()-last.z()), a/(a-b)));
            if (secondInside) output.add(next);
            last = next;
            a = b;
        }
        return output;
    }

    private record Surface(Slot slot,V normal,List<V> vertices,boolean logUv,float tone) {}

    private static void group(Map<Material, List<Surface>> batches, Material mat, Slot slot, V normal, List<V> vertices) {
        if (vertices.size() < 3) return;
        batches.computeIfAbsent(mat, unused -> new ArrayList<>()).add(new Surface(slot,normal,vertices,slot==Slot.EXTERIOR,1));
    }

    private static void groupArt(Map<Material,List<Surface>> batches,Material mat,Slot slot,V normal,List<V> vertices,float tone) {
        if (vertices.size()<3) return;
        batches.computeIfAbsent(mat,id->new ArrayList<>()).add(new Surface(slot,normal,vertices,false,tone));
    }

    private static MeshPartBuilder.VertexInfo vertex(Surface face, V p) {
        V n = face.normal();
        boolean horizontal = face.slot() == Slot.FLOOR || face.slot() == Slot.CEILING && Math.abs(n.y()) > .6;
        double u = horizontal || Math.abs(n.z()) > .5 ? p.x() : p.z();
        double v = horizontal ? p.z() : p.y();
        if (face.slot() == Slot.FOUNDATION) { u /= 2.8; v /= .84; }
        else if (horizontal) { u /= 2.4; v /= 1.26; }
        else { u /= 2.4; v /= .75; }
        return new MeshPartBuilder.VertexInfo().setPos((float)p.x(), (float)p.y(), (float)p.z())
            .setNor((float)n.x(), (float)n.y(), (float)n.z()).setUV((float)u, (float)v);
    }

    private static float[] detailVertex(Surface face, V p) {
        V n = face.normal();
        boolean horizontal = face.slot() == Slot.FLOOR || face.slot() == Slot.ROOF
            || face.slot() == Slot.CEILING && Math.abs(n.y()) > .35;
        boolean xAlong = horizontal || Math.abs(n.z()) > .5;
        double u = xAlong ? p.x() : p.z();
        double v = horizontal ? p.z() : p.y();
        double brightness = face.tone();
        V a = xAlong ? new V(1,0,0) : new V(0,0,1);
        V b = horizontal ? new V(0,0,1) : new V(0,-1,0);
        V tangent = unit(diff(a,offset(new V(0,0,0),n,dot(a,n))));
        if (face.logUv()) {
            long course = (long)Math.floor(face.vertices().stream().mapToDouble(V::y).average().orElseThrow()/.25);
            brightness = .955+.041*Math.sin(course*2.39);
            u = u/3.2 + course*.173;
            v = (v/.25-course)*.56 + course*.361;
        } else if (face.slot() == Slot.FOUNDATION) { u /= 2.8; v /= .84; }
        else if (face.slot() == Slot.ROOF) { u /= 1.5; v /= 1.65; }
        else if (horizontal) { u /= 2.4; v /= 1.26; }
        else { u /= 2.4; v /= .96; }
        float gray = (float)brightness;
        return new float[]{(float)p.x(), (float)p.y(), (float)p.z(), (float)n.x(), (float)n.y(), (float)n.z(),
            (float)tangent.x(), (float)tangent.y(), (float)tangent.z(), dot(cross(n,tangent),b) > 0 ? 1 : -1,
            (float)u, (float)v, gray, gray, gray, 1};
    }

    private static V diff(V a, V b) { return new V(a.x()-b.x(),a.y()-b.y(),a.z()-b.z()); }

    private Material finish(String hex, Texture texture) {
        String key = hex + (texture == null ? "" : ":" + texture.getTextureObjectHandle());
        return palette.computeIfAbsent(key, id -> {
            Material material = Daylight.matte(hex);
            if (texture != null) material.set(PBRTextureAttribute.createBaseColorTexture(texture));
            return material;
        });
    }

    private static Texture texture(String file) {
        Texture texture = new Texture(Gdx.files.classpath(RESOURCES+file+".png"), true);
        texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
        texture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
        return texture;
    }

    private enum Axis {
        X(1,0,0), Y(0,1,0), Z(0,0,1);
        final int x, y, z;
        Axis(int x, int y, int z) {this.x=x;this.y=y;this.z=z;}
        double at(V p) { return x*p.x()+y*p.y()+z*p.z(); }
    }

    private record Profile(double pitch, double[] stations, double[] offsets) {
        double at(double position) {
            double point = position/pitch - Math.floor(position/pitch);
            for (int i = 1; i < stations.length; i++) {
                if (point <= stations[i]) {
                    double f = (point-stations[i-1])/(stations[i]-stations[i-1]);
                    return offsets[i-1] + f*(offsets[i]-offsets[i-1]);
                }
            }
            return offsets[offsets.length-1];
        }
    }

    private static V offset(V p,V d,double amount) {
        return new V(p.x()+d.x()*amount,p.y()+d.y()*amount,p.z()+d.z()*amount);
    }

    private static double areaSquared(V a, V b, V c) {
        double x=b.x()-a.x(), y=b.y()-a.y(), z=b.z()-a.z(), X=c.x()-a.x(), Y=c.y()-a.y(), Z=c.z()-a.z();
        return lengthSquared(new V(y*Z-z*Y,z*X-x*Z,x*Y-y*X));
    }

    private static double lengthSquared(V a) { return a.x()*a.x()+a.y()*a.y()+a.z()*a.z(); }

    private static V unit(V a) {
        return offset(new V(0,0,0), a, 1/Math.sqrt(lengthSquared(a)));
    }

    void discard(Mesh mesh) {
        if (meshes.remove(mesh.model())) mesh.model().dispose();
    }

    @Override public void close() {
        for (Model mesh : meshes) mesh.dispose();
        phaseTextures.values().forEach(Texture::dispose);
        finishes.close();
    }
}
