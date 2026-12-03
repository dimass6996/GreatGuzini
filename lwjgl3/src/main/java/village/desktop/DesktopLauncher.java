package village.desktop;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import village.building.BuildingKitLab;
import village.building.core.BuildingCoreLab;
import village.gallery.AssetGallery;
import village.nature.NaturePrototype;
import village.nature.NatureQuality;
import village.region.RegionReview;

import java.nio.file.Path;

public final class DesktopLauncher {
    private DesktopLauncher() {}

    public static void main(String[] args) {
        Path models = Path.of("game/assets/processed");
        Path captures = null;
        String category = null;
        String scene = "gallery";
        String view = null;
        String qualityName = "low";
        boolean detailCaptures = false;
        boolean regionTours = false;
        boolean forestStudy = false;
        boolean cliffStudy = false;
        boolean cliffBaseline = false;
        boolean cliffDebug = false;
        boolean geologyReview = false;
        boolean geologyBaseline = false;
        boolean geologyDebug = false;
        boolean terrainReview = false;
        boolean bareTerrain = false;
        String artMode = null;
        String cliffPreset = null;
        int width = 1280;
        int height = 720;
        for (String arg : args) {
            if (arg.startsWith("--assets=")) models = Path.of(arg.substring("--assets=".length()));
            else if (arg.startsWith("--capture=")) captures = Path.of(arg.substring("--capture=".length()));
            else if (arg.startsWith("--category=")) category = arg.substring("--category=".length());
            else if (arg.startsWith("--scene=")) scene = arg.substring("--scene=".length());
            else if (arg.startsWith("--view=")) view = arg.substring("--view=".length());
            else if (arg.startsWith("--quality=")) qualityName = arg.substring("--quality=".length());
            else if (arg.startsWith("--size=")) {
                String[] resolution = arg.substring("--size=".length()).split("x", -1);
                if (resolution.length != 2) throw new IllegalArgumentException("Expected --size=WIDTHxHEIGHT");
                width = Integer.parseInt(resolution[0]);
                height = Integer.parseInt(resolution[1]);
                if (width < 800 || height < 500) throw new IllegalArgumentException("Minimum window size is 800x500");
            }
            else if (arg.equals("--model-details")) detailCaptures = true;
            else if (arg.equals("--region-tours")) regionTours = true;
            else if (arg.equals("--forest-study")) forestStudy = true;
            else if (arg.equals("--cliff-study")) cliffStudy = true;
            else if (arg.equals("--cliff-baseline")) cliffBaseline = true;
            else if (arg.equals("--cliff-debug")) cliffDebug = true;
            else if (arg.equals("--environment-art")) artMode = "art";
            else if (arg.equals("--art-baseline")) artMode = "baseline";
            else if (arg.equals("--terrain-review")) terrainReview = true;
            else if (arg.equals("--bare-terrain")) bareTerrain = true;
            else if (arg.equals("--geology-review")) geologyReview = true;
            else if (arg.equals("--geology-baseline")) geologyBaseline = true;
            else if (arg.equals("--geology-debug")) geologyDebug = true;
            else if (arg.startsWith("--cliff-preset=")) cliffPreset = arg.substring("--cliff-preset=".length());
            else throw new IllegalArgumentException("Unknown option: " + arg);
        }
        if (detailCaptures && (!scene.equals("gallery") || captures == null)) {
            throw new IllegalArgumentException("--model-details requires --scene=gallery and --capture=<dir>");
        }
        if (regionTours && (!scene.equals("region") || captures == null || view != null)) {
            throw new IllegalArgumentException("--region-tours requires --scene=region and --capture=<dir>");
        }
        if (cliffStudy && (!scene.equals("region") || forestStudy || regionTours)
            || (cliffBaseline || cliffDebug || cliffPreset != null) && !cliffStudy || cliffBaseline && cliffDebug) {
            throw new IllegalArgumentException("Expected --scene=region --cliff-study for cliff review options");
        }
        if (cliffStudy && cliffPreset == null) cliffPreset = cliffBaseline ? "original" : "natural-terrace";
        if ((geologyReview || geologyBaseline || geologyDebug)
            && (!scene.equals("region") || cliffStudy || geologyReview && (forestStudy || regionTours)
                || geologyDebug && (geologyBaseline || forestStudy))) {
            throw new IllegalArgumentException("Expected --scene=region for geology review options");
        }

        if (terrainReview && (!scene.equals("region") || cliffStudy || forestStudy || regionTours || geologyReview || geologyBaseline)
            || bareTerrain && !scene.equals("region")) {
            throw new IllegalArgumentException("Expected --scene=region for terrain review options");
        }

        if (artMode != null && (!scene.equals("region") || terrainReview || geologyReview || geologyBaseline
            || regionTours || forestStudy || cliffStudy || bareTerrain)) {
            throw new IllegalArgumentException("Environment Art requires the regular region");
        }

        NatureQuality quality = NatureQuality.load(qualityName);
        ApplicationListener testScene = switch (scene) {
            case "gallery" -> new AssetGallery(models, captures, category, detailCaptures);
            case "building-core" -> new BuildingCoreLab(captures, view);
            case "building" -> new BuildingKitLab(models, captures, view);
            case "building-art" -> new BuildingKitLab(models, captures, view, true);
            case "nature" -> new NaturePrototype(models, captures, view, quality);
            case "region" -> new RegionReview(models, captures, view, quality, regionTours, forestStudy, cliffPreset,
                cliffBaseline, cliffDebug, geologyReview, geologyBaseline, geologyDebug, terrainReview, bareTerrain, artMode);
            default -> throw new IllegalArgumentException("Expected --scene=gallery, nature, region, building, building-art or building-core");
        };
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle(scene.equals("building-core") ? "VILLAGE | Building Core Lab"
            : scene.startsWith("building") ? "VILLAGE | Building Kit Lab" : "VILLAGE");
        if (scene.equals("region")) {
            config.setOpenGLEmulation(Lwjgl3ApplicationConfiguration.GLEmulation.GL30, 3, 2);
        }
        config.setWindowedMode(width, height);
        config.setWindowSizeLimits(800, 500, -1, -1);
        config.setBackBufferConfig(8, 8, 8, 8, 24, 0, scene.equals("gallery") ? 4 : quality.msaa());
        config.disableAudio(true);
        config.setInitialVisible(captures == null);
        config.useVsync(captures == null);
        config.setForegroundFPS(captures == null ? 60 : 0);
        new Lwjgl3Application(testScene, config);
    }
}
