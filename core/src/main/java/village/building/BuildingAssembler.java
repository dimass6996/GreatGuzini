package village.building;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.ArrayList;
import java.util.List;

import static village.building.BuildingPartDefinition.Movement.HINGE;
import static village.building.BuildingPartDefinition.Movement.SLIDE;

final class BuildingAssembler {
    @FunctionalInterface interface Ground { float height(float x, float z); }

    record Placed(BuildingPartInstance instance, BuildingPartDefinition definition) {
        Matrix4 transform() {
            Matrix4 matrix = new Matrix4().setToTranslation(instance.x, instance.y, instance.z)
                .rotate(Vector3.Y, -90 * instance.turn);
            if (definition.movement() == HINGE) matrix.rotate(Vector3.Y, -89 * instance.open);
            if (definition.movement() == SLIDE) {
                matrix.translate(0, 2.51f * instance.open, 0).rotate(Vector3.X, 90 * instance.open);
            }
            return matrix;
        }

        BuildingPartDefinition.Bounds worldBox(BuildingPartDefinition.Bounds bounds) {
            if (definition.movement() == BuildingPartDefinition.Movement.STATIC || instance.open == 0) {
                return bounds.placed(instance);
            }
            return bounds.transformed(transform());
        }
    }

    private final BuildingKit kit;

    BuildingAssembler(BuildingKit kit) {
        this.kit = kit;
    }

    List<Placed> assemble(BuildingBlueprint blueprint) {
        return blueprint.parts.stream().map(part -> new Placed(part, kit.part(part.part))).toList();
    }

    /** Preserve floor elevation and select catalogue foundation lengths from the surveyed low point. */
    void fitFoundation(BuildingBlueprint blueprint, Ground ground) {
        for (Placed placed : assemble(blueprint)) {
            var definition = placed.definition();
            var instance = placed.instance();
            if (definition.type() != BuildingPartDefinition.Type.FOUNDATION) continue;
            float lowest = Float.POSITIVE_INFINITY;
            for (var box : definition.collision()) {
                for (float x : new float[]{box.minX(), (box.minX() + box.maxX()) / 2, box.maxX()}) {
                    for (float z : new float[]{box.minZ(), (box.minZ() + box.maxZ()) / 2, box.maxZ()}) {
                        Vector3 point = instance.transform(x, 0, z);
                        lowest = Math.min(lowest, ground.height(point.x, point.z));
                    }
                }
            }
            float depth = Math.max(.5f, (float) Math.ceil((instance.y - lowest + .12f) * 2) / 2);
            if (depth > 3) throw new IllegalArgumentException("Foundation exceeds kit depth at " + instance.id);
            String prefix = definition.id().startsWith("foundation-corner") ? "foundation-corner-"
                : definition.id().substring(0, definition.id().lastIndexOf('-') + 1);
            String id = prefix + switch ((int) (depth * 2)) {
                case 1 -> "half";
                case 2 -> "1";
                case 3 -> "1h";
                case 4 -> "2";
                case 5 -> "2h";
                case 6 -> "3";
                default -> throw new IllegalStateException();
            };
            instance.part = kit.part(id).id();
        }
    }

    static final class WalkSpace {
        private record Volume(Placed part, BuildingPartDefinition.Bounds local, BuildingPartDefinition.Bounds world) {}
        private final List<Volume> floors = new ArrayList<>();
        private final List<Volume> blockers = new ArrayList<>();
        private final List<Volume> moving = new ArrayList<>();
        private final Ground ground;
        private final List<BuildingPartDefinition.Bounds> furniture;

        WalkSpace(List<Placed> parts, Ground ground) {
            this(parts, ground, List.of());
        }

        WalkSpace(List<Placed> parts, Ground ground, List<BuildingPartDefinition.Bounds> furniture) {
            this.ground = ground;
            this.furniture = furniture;
            for (Placed placed : parts) {
                for (var bounds : placed.definition().collision()) {
                    Volume volume = new Volume(placed, bounds, bounds.placed(placed.instance()));
                    if (!placed.definition().support().isEmpty()) floors.add(volume);
                    if (placed.definition().movement() == BuildingPartDefinition.Movement.STATIC) blockers.add(volume);
                    else moving.add(volume);
                }
            }
        }

        float floor(float x, float z, float previous) {
            float highest = ground.height(x, z);
            for (Volume volume : floors) {
                var bounds = volume.world();
                if (bounds.maxY() <= previous + .24f && bounds.maxY() > highest && bounds.covers(x, z, .01f)) {
                    highest = bounds.maxY();
                }
            }
            return highest;
        }

        boolean canEnter(float x, float z, float previous) {
            float floor = floor(x, z, previous);
            var capsuleBounds = new BuildingPartDefinition.Bounds(x - .24f, floor + .025f, z - .24f,
                x + .24f, floor + 1.78f, z + .24f);
            for (Volume obstacle : blockers) {
                String support = obstacle.part().definition().support();
                if (!support.isEmpty() && obstacle.world().maxY() <= floor + .24f) continue;
                if (obstacle.world().overlaps(capsuleBounds, .005f)) return false;
            }
            for (Volume obstacle : moving) {
                if (obstacle.part().worldBox(obstacle.local()).overlaps(capsuleBounds, .005f)) return false;
            }
            for (var prop : furniture) {
                if (prop.overlaps(capsuleBounds,.005f)) return false;
            }
            return true;
        }
    }
}
