package village.desktop;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import village.building.BuildingKitLab;
import village.building.art.CountrysideArtLab;
import village.building.core.BuildingCoreLab;
import village.building.core.GameplayBuildingLab;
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
        boolean windowed = false;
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
                windowed = true;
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
            case "modular-gallery" -> new GameplayBuildingLab(captures,true);
            case "gameplay-building" -> new GameplayBuildingLab(captures);
            case "building-core" -> new BuildingCoreLab(captures, view);
            case "building" -> new BuildingKitLab(models, captures, view);
            case "countryside-building" -> new GameplayBuildingLab(captures, false, true);
            case "high-tech-lab" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.HIGH_TECH_LAB);
            case "high-tech-build" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.HIGH_TECH_BUILD);
            case "high-tech-baseline" -> new GameplayBuildingLab(captures,false,true,GameplayBuildingLab.Review.HIGH_TECH_BASELINE);
            case "brick-collection-lab" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.BRICK_LAB);
            case "brick-collection-build" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.BRICK_BUILD);
            case "architecture-asset-lab" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.IMPORT_LAB);
            case "architecture-asset-build" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.IMPORT_BUILD);
            case "architecture-asset-restore" -> new GameplayBuildingLab(captures,false,false,GameplayBuildingLab.Review.IMPORT_RESTORE);
            case "architecture-asset-baseline" -> new GameplayBuildingLab(captures,false,true,GameplayBuildingLab.Review.IMPORT_BASELINE);
            case "architecture-collections" -> new GameplayBuildingLab(captures,false,true,GameplayBuildingLab.Review.COLLECTION_BUILD);
            case "architecture-restore" -> new GameplayBuildingLab(
                java.util.Objects.requireNonNull(captures,"Architecture restore requires --capture=<dir>"),
                false,true,GameplayBuildingLab.Review.COLLECTION_RESTORE);
            case "collection-study" -> new GameplayBuildingLab(captures,false,true,GameplayBuildingLab.Review.COLLECTION_STUDY);
            case "building-catalog" -> new GameplayBuildingLab(captures, false, true, GameplayBuildingLab.Review.CATALOG_BUILD);
            case "building-catalog-restore" -> new GameplayBuildingLab(
                java.util.Objects.requireNonNull(captures, "Catalog restore requires --capture=<dir>"),
                false, true, GameplayBuildingLab.Review.CATALOG_RESTORE);
            case "countryside-art" -> new CountrysideArtLab(captures, true);
            case "countryside-phase-a" -> new CountrysideArtLab(captures, false);
            case "building-art" -> new BuildingKitLab(models, captures, view, true);
            case "nature" -> new NaturePrototype(models, captures, view, quality);
            case "region" -> new RegionReview(models, captures, view, quality, regionTours, forestStudy, cliffPreset,
                cliffBaseline, cliffDebug, geologyReview, geologyBaseline, geologyDebug, terrainReview, bareTerrain, artMode);
            case "world-building" -> new RegionReview(models,captures,view,quality,false,false,null,false,false,
                false,false,false,false,false,null,true);
            case "world-physics-audit" -> RegionReview.physicsAudit(models,captures,quality);
            case "physics-core" -> new village.physics.lab.PhysicsCoreLab(captures);
            case "physical-hands" -> new village.character.CharacterPhysicsLab(models,captures,true);
            case "character-physics" -> new village.character.CharacterPhysicsLab(models,captures);
            case "character-customization" -> new village.character.CharacterCustomizationLab(captures);
            case "vehicle-physics" -> new village.vehicle.VehiclePhysicsLab(models,captures);
            case "vehicle-preparation" -> new village.vehicle.VehiclePreparationLab(models,captures);
            case "character-creator" -> new village.character.CharacterCreator(models,captures);
            default -> throw new IllegalArgumentException("Expected --scene=gallery, nature, region, building, building-art, building-core, gameplay-building, modular-gallery, architecture-asset-lab, architecture-asset-build, countryside-phase-a, countryside-art, countryside-building, building-catalog or building-catalog-restore");
        };
        Lwjgl3ApplicationConfiguration config = new Lwjgl3ApplicationConfiguration();
        config.setTitle(scene.equals("modular-gallery") ? "VILLAGE | Modular Stair Gallery"
            : scene.equals("gameplay-building") ? "VILLAGE | Gameplay Building Lab"
            : scene.equals("building-core") ? "VILLAGE | Building Core Lab"
            : scene.equals("world-building") ? "VILLAGE | World Building Playtest · R2"
            : scene.equals("world-physics-audit") ? "VILLAGE | World Physics Audit Lab"
            : scene.equals("physics-core") ? "VILLAGE | Physics Core Lab"
            : scene.equals("physical-hands") ? "ДЕРЕВНЯ | Полигон физических рук"
            : scene.equals("character-physics") ? "ДЕРЕВНЯ | Полигон персонажей"
            : scene.equals("character-customization") ? "VILLAGE | Character Customization Lab"
            : scene.equals("vehicle-physics") ? "ДЕРЕВНЯ | Автополигон"
            : scene.equals("vehicle-preparation") ? "ДЕРЕВНЯ | Гараж ВАЗ-2106"
            : scene.equals("character-creator") ? "ДЕРЕВНЯ | Редактор персонажа"
            : scene.startsWith("high-tech-") ? "VILLAGE | High-Tech Collection"
            : scene.startsWith("brick-collection-") ? "VILLAGE | Brick Collection Lab"
            : scene.startsWith("architecture-asset-") ? "VILLAGE | Architecture Asset Lab"
            : scene.startsWith("architecture-") ? "VILLAGE | Architecture Collections"
            : scene.startsWith("building-catalog") ? "VILLAGE | Building Catalog"
            : scene.equals("countryside-building") ? "VILLAGE | Countryside Building Lab"
            : scene.startsWith("building") ? "VILLAGE | Building Kit Lab" : "VILLAGE");
        if (scene.equals("region") || scene.equals("world-building") || scene.equals("world-physics-audit")
            || scene.equals("physical-hands") || scene.equals("character-physics") || scene.equals("character-customization") || scene.equals("character-creator") || scene.equals("vehicle-preparation") || scene.equals("vehicle-physics")) {
            config.setOpenGLEmulation(Lwjgl3ApplicationConfiguration.GLEmulation.GL30, 3, 2);
        }
        if (captures == null && !windowed) {
            config.setFullscreenMode(Lwjgl3ApplicationConfiguration.getDisplayMode());
        } else {
            config.setWindowedMode(width, height);
        }
        config.setWindowSizeLimits(800, 500, -1, -1);
        config.setBackBufferConfig(8, 8, 8, 8, 24, 0, scene.equals("gallery") ? 4 : quality.msaa());
        config.disableAudio(!scene.equals("vehicle-physics"));
        config.setInitialVisible(captures == null);
        config.useVsync(captures == null);
        config.setForegroundFPS(captures == null ? 60 : 0);
        new Lwjgl3Application(captures == null ? new FullscreenShortcut(testScene, width, height) : testScene, config);
    }
}
