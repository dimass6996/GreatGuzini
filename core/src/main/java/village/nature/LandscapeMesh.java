package village.nature;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.VertexAttributes.Usage;
import com.badlogic.gdx.graphics.g3d.Material;
import com.badlogic.gdx.graphics.g3d.Model;
import com.badlogic.gdx.graphics.g3d.utils.MeshPartBuilder;
import com.badlogic.gdx.graphics.g3d.utils.ModelBuilder;
import com.badlogic.gdx.math.Vector3;
import village.render.Daylight;

import java.util.List;

final class LandscapeMesh {
    private static final long ATTRIBUTES = Usage.Position | Usage.Normal | Usage.ColorUnpacked;
    private static final int CHUNK_CELLS = 36;

    private LandscapeMesh() {}

    static Model ground(GroundSurface ground) {
        ModelBuilder model = new ModelBuilder();
        Material material = Daylight.matte("ffffff");
        model.begin();
        int n = ground.segments();
        for (int z = 0; z < n; z += CHUNK_CELLS) {
            for (int x = 0; x < n; x += CHUNK_CELLS) {
                var chunk = model.part("ground-" + x + "-" + z, GL20.GL_TRIANGLES, ATTRIBUTES, material);
                groundChunk(ground, chunk, x, z, Math.min(n, x + CHUNK_CELLS), Math.min(n, z + CHUNK_CELLS));
            }
        }
        return model.end();
    }

    private static void groundChunk(GroundSurface ground, MeshPartBuilder mesh,
                                    int col, int row, int endCol, int endRow) {
        short[][] indices = new short[endRow - row + 1][endCol - col + 1];
        MeshPartBuilder.VertexInfo vertex = new MeshPartBuilder.VertexInfo();
        Color tint = new Color();
        Vector3 normal = new Vector3();
        for (int j = row; j <= endRow; j++) {
            for (int i = col; i <= endCol; i++) {
                float x = ground.world(i);
                float z = ground.world(j);
                ground.normal(x, z, normal);
                ground.color(x, z, normal.y, tint);
                indices[j - row][i - col] = mesh.vertex(vertex.setPos(x, ground.height(x, z), z)
                    .setNor(normal).setCol(tint));
            }
        }
        for (int j = 0; j < endRow - row; j++) {
            for (int i = 0; i < endCol - col; i++) {
                short a = indices[j][i], b = indices[j][i + 1];
                short c = indices[j + 1][i], d = indices[j + 1][i + 1];
                mesh.triangle(a, c, b);
                mesh.triangle(b, c, d);
            }
        }
    }

    static Model horizon(ValleyDesign design) {
        ModelBuilder model = new ModelBuilder();
        Material material = Daylight.matte("ffffff");
        model.begin();
        MeshPartBuilder mesh = model.part("horizon", GL20.GL_TRIANGLES, ATTRIBUTES, material);
        Color distantLight = GroundSurface.linear("758ea8");
        Color distantDark = GroundSurface.linear("536c86");
        Color nearLight = GroundSurface.linear("697f82");
        Color nearDark = GroundSurface.linear("435f66");
        for (int row = 0; row < design.ridges().size(); row++) {
            List<Vector3> ridge = design.ridges().get(row);
            Color light = row == 0 ? distantLight : nearLight;
            Color dark = row == 0 ? distantDark : nearDark;
            for (int i = 0; i < ridge.size() - 1; i++) {
                Vector3 a = ridge.get(i), b = ridge.get(i + 1);
                Vector3 foothill = new Vector3(a).lerp(b, 0.48f);
                foothill.y *= row == 0 ? 0.38f : 0.34f;
                foothill.z += 52;
                Vector3 lowA = new Vector3(a.x - 55, -8, a.z + 133);
                Vector3 lowB = new Vector3(b.x - 55, -8, b.z + 133);
                triangle(mesh, a, foothill, b, dark);
                triangle(mesh, a, lowA, foothill, light);
                triangle(mesh, foothill, lowB, b, light);
                triangle(mesh, lowA, lowB, foothill, dark);
            }
        }
        MeshPartBuilder base = model.part("valley-beyond-prototype", GL20.GL_TRIANGLES, ATTRIBUTES, material);
        Color ground = GroundSurface.linear("759355");
        triangle(base, new Vector3(-800, -5, -750), new Vector3(-800, -5, 800),
            new Vector3(800, -5, -750), ground);
        triangle(base, new Vector3(800, -5, -750), new Vector3(-800, -5, 800),
            new Vector3(800, -5, 800), ground);
        return model.end();
    }

    private static void triangle(MeshPartBuilder mesh, Vector3 a, Vector3 b, Vector3 c, Color tint) {
        Vector3 normal = new Vector3(b).sub(a).crs(new Vector3(c).sub(a)).nor();
        mesh.triangle(new MeshPartBuilder.VertexInfo().setPos(a).setNor(normal).setCol(tint),
            new MeshPartBuilder.VertexInfo().setPos(b).setNor(normal).setCol(tint),
            new MeshPartBuilder.VertexInfo().setPos(c).setNor(normal).setCol(tint));
    }
}
