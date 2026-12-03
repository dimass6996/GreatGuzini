package village.building;

import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Vector3;

import java.util.List;

public record BuildingPartDefinition(String id, int version, Type type, String model,
                                     Vector3 dimensions, Vector3 pivot, Bounds bounds,
                                     List<Integer> orientations, List<BuildingSocket> sockets,
                                     List<Bounds> collision, List<String> slots, Movement movement,
                                     String opening, String support, String placement, int triangles) {
    public enum Type { WALL, CORNER, FRAME, LEAF, SLAB, FOUNDATION, STAIR, ROOF, GABLE, TRIM, COLUMN, RAIL }
    public enum Movement { STATIC, HINGE, SLIDE }

    public record Bounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        public boolean overlaps(Bounds other, float epsilon) {
            return Math.min(maxX, other.maxX) - Math.max(minX, other.minX) > epsilon
                && Math.min(maxY, other.maxY) - Math.max(minY, other.minY) > epsilon
                && Math.min(maxZ, other.maxZ) - Math.max(minZ, other.minZ) > epsilon;
        }

        public boolean covers(float x, float z, float margin) {
            return x >= minX - margin && x <= maxX + margin && z >= minZ - margin && z <= maxZ + margin;
        }

        Bounds transformed(Matrix4 transform) {
            var result = new com.badlogic.gdx.math.collision.BoundingBox().inf();
            for (float x : new float[]{minX, maxX}) {
                for (float y : new float[]{minY, maxY}) {
                    for (float z : new float[]{minZ, maxZ}) {
                        result.ext(new Vector3(x,y,z).mul(transform));
                    }
                }
            }
            return new Bounds(result.min.x,result.min.y,result.min.z,result.max.x,result.max.y,result.max.z);
        }

        public Bounds placed(BuildingPartInstance part) {
            Vector3 a = part.transform(minX, minY, minZ);
            Vector3 b = part.transform(maxX, maxY, maxZ);
            return new Bounds(Math.min(a.x, b.x), a.y, Math.min(a.z, b.z), Math.max(a.x, b.x), b.y, Math.max(a.z, b.z));
        }
    }
}
