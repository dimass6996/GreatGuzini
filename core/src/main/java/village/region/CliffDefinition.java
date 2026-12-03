package village.region;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

record CliffDefinition(String id, long seed, int side, List<Knot> knots, float incline, float step,
                       List<Shelf> shelves, Noise noise, Stone stone, Protection protection, float plateauDepth,
                       List<String> modules, float moduleOverlap, Scree scree, List<RegionDesign.Point> grove,
                       List<RegionDesign.View> views, Style style, Relief relief) {
    record Knot(float x, float z, float foot, float crest) {}
    record Shelf(float height, float width, float epsilon, float tilt) {}
    record Noise(float large, float largePeriod, float fine, float finePeriod) {}
    record Stone(String type, String face, String seam, String sun, String turf, float fracturePeriod) {}
    record Protection(float road, float bank, float structure, float fade) {}
    record Scree(String model, float chance, float decay, int attempts) {}
    record CascadeBed(String river, float fromZ, float toZ, float lookAhead, float depth, float bankFade) {}
    record Bedrock(float bedAmplitude, float outcropAmplitude, float bedPeriod, float lateralPeriod,
                   float outcropXPeriod, float outcropZPeriod, float dipX, float dipZ) {
        Bedrock {
            if (!(bedAmplitude >= 0 && outcropAmplitude >= 0 && bedPeriod > 0 && lateralPeriod > 0
                && outcropXPeriod > 0 && outcropZPeriod > 0 && Float.isFinite(dipX) && Float.isFinite(dipZ))) {
                throw new IllegalArgumentException("Invalid regional bedrock parameters");
            }
        }
    }
    record Relief(float heightVariation, float inclineVariation, float ledgeLength, float protrusion,
                  float massEmbed, float startBlend, float endBlend, float replaceRockMargin, float horizontalScale,
                  float tipHeight) {
        static final Relief ORIGINAL = new Relief(0, 0, 0, 1, 0, 8, 8, 6, 1, 0);

        Relief {
            if (!(heightVariation >= 0 && heightVariation <= 15 && inclineVariation >= 0 && inclineVariation <= .7
                && ledgeLength >= 0 && ledgeLength <= 200 && protrusion >= 0 && protrusion <= 2
                && massEmbed >= 0 && massEmbed <= .45 && startBlend > 0 && endBlend > 0
                && replaceRockMargin >= 0 && replaceRockMargin <= 80 && horizontalScale >= .2 && horizontalScale <= 1.4
                && tipHeight >= 0 && tipHeight <= 8)) {
                throw new IllegalArgumentException("Invalid cliff relief");
            }
        }
    }
    record Style(float terraceContinuity, float terraceVariation, float rockScale, float fractureDensity,
                 float edgeBevel, float geologicalTilt, float vegetationCoverage, float terrainBlending) {
        static final Style ORIGINAL = new Style(1, 0, 1, 1, 0, 0, 1, 0);

        Style {
            if (!between(terraceContinuity, 0, 1) || !between(terraceVariation, 0, 1)
                || !between(rockScale, .6f, 2.6f) || !between(fractureDensity, 0, 2)
                || !between(edgeBevel, 0, 6) || !between(geologicalTilt, -12, 12)
                || !between(vegetationCoverage, 0, 1) || !between(terrainBlending, 0, 1)) {
                throw new IllegalArgumentException("Invalid cliff style");
            }
        }

        private static boolean between(float value, float low, float high) {
            return value >= low && value <= high;
        }
    }

    CliffDefinition {
        if (knots.size() < 2 || knots.size() > 80 || shelves.size() > 8 || !(step >= 0.6f && step <= 5)
            || !(incline >= 0 && incline <= 2.2f) || !(plateauDepth >= 2 && plateauDepth <= 160)
            || (side != -1 && side != 1) || !(moduleOverlap >= 0 && moduleOverlap <= 0.65f)
            || !(noise.largePeriod() > 0 && noise.finePeriod() > 0 && noise.large() >= 0 && noise.fine() >= 0)
            || !(protection.road() >= 0 && protection.bank() >= 0 && protection.structure() >= 0 && protection.fade() > 0)
            || stone.type().isBlank() || !(stone.fracturePeriod() >= 5 && stone.fracturePeriod() <= 100)
            || !(scree.chance() >= 0 && scree.chance() <= 1 && scree.decay() > 0 && scree.attempts() >= 0 && scree.attempts() <= 10000)) {
            throw new IllegalArgumentException("Invalid cliff parameters for " + id);
        }
        float previous = 0;
        for (Knot knot : knots) {
            if (!(knot.crest() - knot.foot() >= 6 && knot.crest() - knot.foot() <= 140)) {
                throw new IllegalArgumentException("Invalid cliff elevation at " + knot);
            }
        }
        for (Shelf shelf : shelves) {
            if (!(shelf.height() > previous && shelf.width() >= 0 && shelf.epsilon() >= 0.15f
                && Math.abs(shelf.tilt()) <= .12f)) {
                throw new IllegalArgumentException("Invalid or unordered shelf " + shelf);
            }
            previous = shelf.height() + shelf.epsilon();
        }
    }

    static CliffDefinition loadStudy() {
        return loadStudy("original");
    }

    static CliffDefinition loadStudy(String preset) {
        var study = read("/region/cliff-study.json");
        if (preset.equals("original")) return parse(study, null, null);
        var variant = read("/region/cliff-presets.json").get(preset);
        if (variant == null) throw new IllegalArgumentException("Unknown cliff preset: " + preset);
        return parse(study, variant, null);
    }

    static List<CliffDefinition> regionCliffs() {
        var study = read("/region/cliff-study.json");
        var presets = read("/region/cliff-presets.json");
        var cliffs = new ArrayList<CliffDefinition>();
        for (var site : read("/region/geology.json").require("cliffs")) {
            cliffs.add(parse(study, presets.require(site.getString("preset")), site));
        }
        for (var site : read("/region/regional-cliffs.json").require("cliffs")) {
            cliffs.add(parse(study, presets.require(site.getString("preset")), site));
        }
        return List.copyOf(cliffs);
    }

    static int verifyRegionCoverage(RegionDesign design, List<CliffDefinition> cliffs) {
        var ids = new HashSet<String>();
        for (var cliff : cliffs) {
            if (!ids.add(cliff.id())) throw new IllegalArgumentException("Duplicate cliff " + cliff.id());
        }
        var required = new HashSet<String>();
        for (var land : design.landforms()) if (!land.kind().equals("hill")) required.add(land.name());
        var coverage = read("/region/regional-cliffs.json").require("coverage");
        for (var entry : coverage) {
            if (!required.remove(entry.name()) || entry.size == 0) {
                throw new IllegalArgumentException("Invalid regional cliff assignment for " + entry.name());
            }
            for (var id : entry) {
                if (!ids.contains(id.asString())) throw new IllegalArgumentException("Unknown cliff section " + id.asString());
            }
        }
        if (!required.isEmpty()) throw new IllegalArgumentException("Missing bedrock coverage for " + required);
        return coverage.size;
    }

    static List<RegionDesign.View> regionViews() {
        var result = new ArrayList<>(views(read("/region/geology.json").require("views")));
        result.addAll(views(read("/region/regional-cliffs.json").require("views")));
        return List.copyOf(result);
    }

    static CascadeBed cascadeBed() {
        var bed = read("/region/geology.json").require("cascadeBed");
        return new CascadeBed(bed.getString("river"), bed.getFloat("fromZ"), bed.getFloat("toZ"),
            bed.getFloat("lookAhead"), bed.getFloat("depth"), bed.getFloat("bankFade"));
    }

    static Bedrock regionalBedrock() {
        var bed = read("/region/regional-cliffs.json").require("bedrock");
        return new Bedrock(bed.getFloat("bedAmplitude"), bed.getFloat("outcropAmplitude"), bed.getFloat("bedPeriod"),
            bed.getFloat("lateralPeriod"), bed.getFloat("outcropXPeriod"), bed.getFloat("outcropZPeriod"),
            bed.getFloat("dipX"), bed.getFloat("dipZ"));
    }

    static NaturalPlacement.Policy placementPolicy() {
        var p = read("/region/geology.json").require("placement");
        return new NaturalPlacement.Policy(p.getFloat("smallEmbed"), p.getFloat("mediumEmbed"), p.getFloat("largeEmbed"),
            p.getFloat("wallNormalEmbed"), p.getFloat("contactTolerance"), p.getFloat("minGroundContact"),
            p.getFloat("minWallContact"), p.getFloat("maxGap"), p.getFloat("maxBoulderTilt"));
    }

    static List<String> presets() {
        var names = new ArrayList<String>();
        for (var entry : read("/region/cliff-presets.json")) names.add(entry.name());
        return List.copyOf(names);
    }

    private static JsonValue read(String path) {
        try (var source = CliffDefinition.class.getResourceAsStream(path)) {
            if (source == null) throw new IllegalStateException("Missing " + path);
            return new JsonReader().parse(source);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonValue setting(JsonValue data, JsonValue variant, JsonValue site, String key) {
        if (site != null && site.has(key)) return site.get(key);
        return variant != null && variant.has(key) ? variant.get(key) : data.require(key);
    }

    private static CliffDefinition parse(JsonValue data, JsonValue variant, JsonValue site) {
        var knots = new ArrayList<Knot>();
        for (var k : site == null ? setting(data, variant, null, "knots") : site.require("knots")) knots.add(new Knot(k.getFloat(0), k.getFloat(1), k.getFloat(2), k.getFloat(3)));
        var shelves = new ArrayList<Shelf>();
        for (var row : setting(data, variant, site, "shelves")) shelves.add(new Shelf(row.getFloat("height"), row.getFloat("width"),
            row.getFloat("epsilon"), row.getFloat("tilt")));
        var n = setting(data, variant, site, "noise");
        var stone = setting(data, variant, site, "stone");
        var p = setting(data, variant, site, "protection");
        var scree = setting(data, variant, site, "scree");
        var grove = new ArrayList<RegionDesign.Point>();
        for (var point : setting(data, variant, site, "grove")) grove.add(new RegionDesign.Point(point.getFloat(0), point.getFloat(1)));
        if (!grove.isEmpty() && grove.size() < 3) throw new IllegalArgumentException("Expected a grove polygon");
        int side = switch (setting(data, variant, site, "outside").asString()) {
            case "left" -> 1;
            case "right" -> -1;
            default -> throw new IllegalArgumentException("Expected left or right cliff normal");
        };
        var r = site == null ? null : site.get("relief");
        var relief = r == null ? Relief.ORIGINAL : new Relief(r.getFloat("heightVariation"), r.getFloat("inclineVariation"),
            r.getFloat("ledgeLength"), r.getFloat("protrusion"), r.getFloat("massEmbed"), r.getFloat("startBlend"),
            r.getFloat("endBlend"), r.getFloat("replaceRockMargin", 6), r.getFloat("horizontalScale", 1),
            r.getFloat("tipHeight", site.has("source") ? 1.8f : 0));
        String id = site != null ? site.getString("id") : variant == null ? data.getString("id") : variant.name();
        return new CliffDefinition(id, setting(data, variant, site, "seed").asLong(), side,
            List.copyOf(knots), setting(data, variant, site, "incline").asFloat(), setting(data, variant, site, "step").asFloat(),
            List.copyOf(shelves),
            new Noise(n.getFloat("large"), n.getFloat("largePeriod"), n.getFloat("fine"), n.getFloat("finePeriod")),
            new Stone(stone.getString("type"), stone.getString("face"), stone.getString("seam"), stone.getString("sun"),
                stone.getString("turf"), stone.getFloat("fracturePeriod")),
            new Protection(p.getFloat("road"), p.getFloat("bank"), p.getFloat("structure"), p.getFloat("fade")),
            setting(data, variant, site, "plateauDepth").asFloat(), List.of(setting(data, variant, site, "modules").asStringArray()),
            setting(data, variant, site, "moduleOverlap").asFloat(),
            new Scree(scree.getString("model"), scree.getFloat("chance"), scree.getFloat("decay"), scree.getInt("attempts")),
            List.copyOf(grove), views(data.require("views")), variant == null ? Style.ORIGINAL : style(setting(data, variant, site, "style")), relief);
    }

    static List<RegionDesign.View> views(JsonValue data) {
        var views = new ArrayList<RegionDesign.View>();
        for (var row : data) views.add(new RegionDesign.View(row.getString("id"), row.getString("eye"),
            location(row.get("position")), location(row.get("target"))));
        return List.copyOf(views);
    }

    private static Style style(JsonValue style) {
        return new Style(style.getFloat("terraceContinuity"), style.getFloat("terraceVariation"),
            style.getFloat("rockScale"), style.getFloat("fractureDensity"), style.getFloat("edgeBevel"),
            style.getFloat("geologicalTilt"), style.getFloat("vegetationCoverage"), style.getFloat("terrainBlending"));
    }

    private static RegionDesign.Location location(JsonValue item) {
        return new RegionDesign.Location(item.getFloat(0), item.getFloat(1), item.getFloat(2));
    }
}
