package village.building;

import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static village.building.BuildingPartDefinition.Type.*;

final class BuildingValidator {
    static final int GRAPHIC_LIMIT = 8;
    static final int PART_LIMIT = 2048;
    private static final int FIXTURE_LIMIT = 256;
    private static final float EPS = .001f;

    record Report(int parts, int matchedSockets, int roofSeams, int foundationSamples, int deckSamples, List<String> problems) {
        void requireValid() {
            if (!problems.isEmpty()) throw new IllegalArgumentException(String.join("\n", problems));
        }
    }

    private record SocketKey(String kind, int x, int y, int z) {
        static SocketKey of(String kind, Vector3 point) {
            return new SocketKey(kind, Math.round(point.x * 1000), Math.round(point.y * 1000), Math.round(point.z * 1000));
        }
    }
    private record Mount(String part, int direction, boolean required) {}

    private final BuildingKit kit;
    private final BuildingAssembler assembler;

    BuildingValidator(BuildingKit kit) {
        this.kit = kit;
        assembler = new BuildingAssembler(kit);
    }

    Report validate(BuildingBlueprint data, BuildingAssembler.Ground ground) {
        List<String> problems = new ArrayList<>();
        if (data.schema != 1 || data.id == null || data.id.isBlank() || data.name == null
            || data.parts == null || data.parts.isEmpty() || data.parts.size() > PART_LIMIT) {
            problems.add("Invalid blueprint header");
            return new Report(0, 0, 0, 0, 0, List.copyOf(problems));
        }

        checkAppearance(data.appearance, problems);
        var mounts = new HashMap<SocketKey, List<Mount>>();
        var ids = new HashSet<String>();
        List<BuildingAssembler.Placed> parts = new ArrayList<>();
        for (var instance : data.parts) {
            if (instance == null || instance.id == null || !ids.add(instance.id)) {
                problems.add("Missing or repeated instance ID");
                continue;
            }
            BuildingPartDefinition definition = kit.parts.get(instance.part);
            if (definition == null || definition.version() != instance.version
                || !definition.orientations().contains(instance.turn)
                || !finite(instance.x, instance.y, instance.z, instance.open)
                || Math.abs(instance.x) > 256 || Math.abs(instance.y) > 64 || Math.abs(instance.z) > 256
                || instance.open < 0 || instance.open > 1 || instance.finish == null || instance.reverseFinish == null
                || data.appearance != null && data.appearance.finishes != null && !instance.finish.isEmpty()
                    && !data.appearance.finishes.containsKey(instance.finish)
                || instance.reverseFinish != null && !instance.reverseFinish.isEmpty()
                    && (data.appearance == null || data.appearance.finishes == null
                        || !data.appearance.finishes.containsKey(instance.reverseFinish)
                        || !definition.placement().equals("int"))
                || definition.movement() == BuildingPartDefinition.Movement.STATIC && instance.open != 0) {
                problems.add("Invalid part instance " + instance.id);
                continue;
            }
            if ((definition.type() == WALL || definition.type() == CORNER || definition.type() == SLAB)
                && (!onGrid(instance.x) || !onGrid(instance.z) || Math.abs(instance.y / 3 - Math.round(instance.y / 3)) > EPS)) {
                problems.add("Main structure is off-grid at " + instance.id);
            }
            for (BuildingSocket socket : definition.sockets()) {
                SocketKey key = SocketKey.of(socket.kind(), socket.placed(instance));
                mounts.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new Mount(instance.id, socket.placedDirection(instance), socket.required()));
            }
            parts.add(new BuildingAssembler.Placed(instance, definition));
        }
        int paired = 0;
        for (var group : mounts.entrySet()) {
            List<Mount> candidates = group.getValue();
            if (candidates.size() == 2 && (candidates.get(0).direction + 2) % 4 == candidates.get(1).direction) paired++;
            else if (candidates.stream().anyMatch(Mount::required)) problems.add("Open or conflicting socket " + group.getKey());
        }
        checkSolidIntersections(parts, problems);
        int roofSeams = checkRoofRuns(parts, problems);
        int contact = ground == null ? 0 : checkFoundation(parts, ground, problems);
        checkLandings(parts, problems);
        int deck = checkDeck(data.decks, parts, problems);
        checkFixtures(data.fixtures, parts, problems);
        return new Report(parts.size(), paired, roofSeams, contact, deck, List.copyOf(problems));
    }

    private static boolean onGrid(float value) {
        return Math.abs(value * 2 - Math.round(value * 2)) < EPS;
    }

    private static boolean finite(float... values) {
        for (float value : values) if (!Float.isFinite(value)) return false;
        return true;
    }

    private void checkAppearance(BuildingAppearance appearance, List<String> problems) {
        if (appearance == null || appearance.slots == null || appearance.finishes == null || appearance.graphics == null) {
            problems.add("Missing appearance");
            return;
        }
        for (String slot : kit.slots) {
            if (!validMaterial(appearance.slots.get(slot))) problems.add("Invalid base material for " + slot);
        }
        if (appearance.finishes.size() > 31) problems.add("Too many finish groups");
        for (var finish : appearance.finishes.values()) {
            if (finish == null || finish.slots == null) {
                problems.add("Missing finish overrides");
                continue;
            }
            for (var entry : finish.slots.entrySet()) {
                if (!kit.slots.contains(entry.getKey()) || !validMaterial(entry.getValue())) {
                    problems.add("Invalid finish override " + entry.getKey());
                }
            }
        }
        Set<String> images = new HashSet<>();
        if (appearance.graphics.size() > GRAPHIC_LIMIT) problems.add("Too many facade layers");
        for (var layer : appearance.graphics) {
            if (layer == null || layer.shape == null || !finite(layer.plane, layer.u, layer.v, layer.width, layer.height, layer.rotation)
                || layer.side < 0 || layer.side > 3 || layer.width <= 0 || layer.height <= 0
                || layer.width > 128 || layer.height > 64 || layer.repeat < 1 || layer.repeat > 12 || !color(layer.color)) {
                problems.add("Invalid facade layer");
            } else if (layer.shape == FacadeGraphicLayer.Shape.IMAGE) {
                if (layer.textureHash == null || !layer.textureHash.matches("[0-9a-f]{64}")) problems.add("Invalid texture hash");
                else images.add(layer.textureHash);
            }
        }
        if (images.size() > 1) problems.add("Maximum one unique image per blueprint");
    }

    private static boolean validMaterial(BuildingMaterialDefinition material) {
        return material != null && material.pattern != null && color(material.color);
    }

    private static boolean color(String value) {
        return value != null && value.matches("[0-9a-fA-F]{6}");
    }

    private record Solid(BuildingAssembler.Placed part, BuildingPartDefinition.Bounds bounds) {}

    private static void checkSolidIntersections(List<BuildingAssembler.Placed> parts, List<String> problems) {
        List<Solid> volume = new ArrayList<>();
        for (var part : parts) {
            var type = part.definition().type();
            if (type == WALL || type == CORNER || type == SLAB) {
                for (var bounds : part.definition().collision()) volume.add(new Solid(part, bounds.placed(part.instance())));
            }
        }
        volume.sort(Comparator.comparingDouble(solid -> solid.bounds.minX()));
        for (int i = 0; i < volume.size(); i++) {
            Solid first = volume.get(i);
            for (int j = i + 1; j < volume.size(); j++) {
                Solid next = volume.get(j);
                if (next.bounds.minX() >= first.bounds.maxX() - EPS) break;
                if (first.part != next.part && first.bounds.overlaps(next.bounds, EPS)) {
                    problems.add("Solid overlap " + first.part.instance().id + " / " + next.part.instance().id);
                }
            }
        }
    }

    private record RoofRun(String profile, int turn, int height, int axis) {}
    private record Span(float start, float end) {}

    private static int checkRoofRuns(List<BuildingAssembler.Placed> parts, List<String> problems) {
        Map<RoofRun, List<Span>> runs = new HashMap<>();
        for (var placed : parts) {
            var d = placed.definition();
            var p = placed.instance();
            if (d.type() != ROOF || d.placement().equals("flat")) continue;
            float start = along(p, p.turn);
            float cross = p.turn % 2 == 0 ? p.z : p.x;
            RoofRun key = new RoofRun(d.placement(), p.turn, Math.round(p.y * 1000), Math.round(cross * 1000));
            runs.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Span(start, start + d.dimensions().x));
        }
        int seams = 0;
        for (var entry : runs.entrySet()) {
            var spans = entry.getValue();
            spans.sort(Comparator.comparingDouble(Span::start));
            RoofRun run = entry.getKey();
            if (run.profile.startsWith("gable-")) {
                var ends = parts.stream()
                    .filter(part -> part.definition().type() == GABLE && part.definition().placement().equals(run.profile)
                        && Math.round(part.instance().y * 1000) == run.height)
                    .mapToDouble(part -> along(part.instance(), run.turn)).sorted().toArray();
                if (ends.length < 2 || spans.getFirst().start > ends[0] - .10f
                    || spans.getLast().end < ends[ends.length - 1] + .10f) {
                    problems.add("Gable roof does not cover both ends " + run);
                }
            }
            for (int i = 1; i < spans.size(); i++) {
                if (Math.abs(spans.get(i).start - spans.get(i - 1).end) > EPS) {
                    problems.add("Roof run gap or overlap " + entry.getKey() + " at " + spans.get(i).start);
                } else seams++;
            }
        }
        // Each flat roof rectangular tile needs non-overlapping coverage with its neighbors.
        var flatTiles = parts.stream().filter(p -> p.definition().type() == ROOF && p.definition().placement().equals("flat")).toList();
        for (int i = 0; i < flatTiles.size(); i++) {
            var first = flatTiles.get(i);
            var a = first.definition().collision().getFirst().placed(first.instance());
            for (int j = i + 1; j < flatTiles.size(); j++) {
                var next = flatTiles.get(j);
                var b = next.definition().collision().getFirst().placed(next.instance());
                if (a.overlaps(b, EPS)) problems.add("Overlapping flat roof " + first.instance().id + " / " + next.instance().id);
                boolean xEdge = Math.abs(a.maxX() - b.minX()) < EPS || Math.abs(b.maxX() - a.minX()) < EPS;
                boolean zEdge = Math.abs(a.maxZ() - b.minZ()) < EPS || Math.abs(b.maxZ() - a.minZ()) < EPS;
                float zOverlap = Math.min(a.maxZ(), b.maxZ()) - Math.max(a.minZ(), b.minZ());
                float xOverlap = Math.min(a.maxX(), b.maxX()) - Math.max(a.minX(), b.minX());
                if (Math.abs(a.minY() - b.minY()) < EPS && (xEdge && zOverlap > EPS || zEdge && xOverlap > EPS)) seams++;
            }
        }
        if (!flatTiles.isEmpty()) {
            float roofY = flatTiles.getFirst().instance().y;
            var planes = flatTiles.stream().map(tile -> tile.definition().collision().getFirst().placed(tile.instance())).toList();
            for (var part : parts) {
                if (part.definition().type() != SLAB || Math.abs(part.instance().y - roofY) > EPS) continue;
                var slab = part.definition().collision().getFirst().placed(part.instance());
                for (float x = slab.minX() + .125f; x < slab.maxX(); x += .25f) {
                    for (float z = slab.minZ() + .125f; z < slab.maxZ(); z += .25f) {
                        float sx = x, sz = z;
                        if (planes.stream().noneMatch(r -> Math.abs(r.minY() - roofY) < EPS && r.covers(sx, sz, 0))) {
                            problems.add("Open flat roof above " + part.instance().id);
                            x = slab.maxX();
                            break;
                        }
                    }
                }
            }
        }
        return seams;
    }

    private static float along(BuildingPartInstance part, int direction) {
        return switch (direction) {
            case 0 -> part.x;
            case 1 -> part.z;
            case 2 -> -part.x;
            default -> -part.z;
        };
    }

    private static int checkDeck(List<BuildingBlueprint.Deck> declarations, List<BuildingAssembler.Placed> parts,
                                 List<String> problems) {
        if (declarations == null || declarations.isEmpty()) return 0;
        if (declarations.size() > 24) {
            problems.add("Too many deck regions");
            return 0;
        }
        var slabs = parts.stream().filter(part -> part.definition().type() == SLAB)
            .map(part -> part.definition().collision().getFirst().placed(part.instance())).toList();
        int inspected = 0;
        for (var deck : declarations) {
            if (deck == null || !validRectangle(deck) || !Float.isFinite(deck.y) || deck.holes == null
                || deck.holes.size() > 12 || deck.holes.stream().anyMatch(hole -> !validRectangle(hole))) {
                problems.add("Invalid deck dimensions or voids");
                continue;
            }
            var level = slabs.stream().filter(s -> Math.abs(s.maxY() - deck.y) < EPS).toList();
            boolean defect = false;
            for (float x = deck.x + .25f; x < deck.x + deck.width; x += .5f) {
                for (float z = deck.z + .25f; z < deck.z + deck.depth; z += .5f) {
                    float px = x, pz = z;
                    boolean voidExpected = deck.holes.stream().anyMatch(hole -> hole.contains(px,pz));
                    boolean covered = level.stream().anyMatch(slab -> slab.covers(px,pz,0));
                    if (voidExpected == covered) defect = true;
                    inspected++;
                }
            }
            if (defect) problems.add("Unexpected gap or sealed void in deck at y=" + deck.y);
        }
        return inspected;
    }

    private void checkFixtures(List<BuildingFixtureInstance> fixtures, List<BuildingAssembler.Placed> parts,
                               List<String> problems) {
        if (fixtures == null || fixtures.size() > FIXTURE_LIMIT) {
            problems.add("Invalid fixture list");
            return;
        }
        var floors = parts.stream().filter(p -> p.definition().type() == SLAB)
            .map(p -> p.definition().collision().getFirst().placed(p.instance())).toList();
        var ids = new HashSet<String>();
        for (var item : fixtures) {
            if (item == null || item.id == null || !ids.add(item.id) || !kit.fixtures.containsKey(item.prop)
                || !finite(item.x,item.y,item.z,item.yaw) || Math.abs(item.x) > 256 || Math.abs(item.z) > 256
                || Math.abs(item.y) > 64) {
                problems.add("Invalid fixture");
                continue;
            }
            if (kit.fixtures.get(item.prop).socket().equals("floor")
                && floors.stream().noneMatch(floor -> Math.abs(floor.maxY()-item.y) < .065f && floor.covers(item.x,item.z,0))) {
                problems.add("Fixture lacks floor support " + item.id);
            }
        }
    }

    private static boolean validRectangle(BuildingBlueprint.Rectangle box) {
        return box != null && finite(box.x,box.z,box.width,box.depth) && Math.abs(box.x) <= 256 && Math.abs(box.z) <= 256
            && box.width >= .5f && box.depth >= .5f && box.width <= 64 && box.depth <= 64
            && onGrid(box.x) && onGrid(box.z) && onGrid(box.width) && onGrid(box.depth);
    }

    private static int checkFoundation(List<BuildingAssembler.Placed> parts, BuildingAssembler.Ground ground, List<String> problems) {
        int count = 0;
        for (var part : parts) {
            if (part.definition().type() != FOUNDATION) continue;
            boolean unsupported = false;
            for (var bounds : part.definition().collision()) {
                var box = bounds.placed(part.instance());
                for (float x : new float[]{box.minX(), (box.minX() + box.maxX()) / 2, box.maxX()}) {
                    for (float z : new float[]{box.minZ(), (box.minZ() + box.maxZ()) / 2, box.maxZ()}) {
                        float y = ground.height(x, z);
                        if (!Float.isFinite(y) || y < box.minY() + .02f || y > box.maxY() - .02f) unsupported = true;
                        count++;
                    }
                }
            }
            if (unsupported) problems.add("Foundation outside ground envelope " + part.instance().id);
        }
        return count;
    }

    private static void checkLandings(List<BuildingAssembler.Placed> parts, List<String> problems) {
        var slabs = parts.stream().filter(part -> part.definition().type() == SLAB)
            .map(part -> part.definition().collision().getFirst().placed(part.instance())).toList();
        for (var part : parts) {
            if (!part.definition().support().equals("STAIRS")) continue;
            var p = part.instance();
            Vector3 landing = p.transform(.625f, 3, 4.12f);
            if (slabs.stream().noneMatch(s -> Math.abs(s.maxY() - landing.y) < EPS && s.covers(landing.x, landing.z, 0))) {
                problems.add("Missing stair landing " + p.id);
            }
            for (float z = .5f; z < 4; z += .25f) {
                Vector3 point = p.transform(.625f, 3, z);
                if (slabs.stream().anyMatch(s -> Math.abs(s.maxY() - point.y) < EPS && s.covers(point.x, point.z, -.04f))) {
                    problems.add("Slab intersects stair headroom " + p.id);
                    break;
                }
            }
        }
    }
}
