package village.region;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

record EnvironmentArtDesign(long seed, JsonValue palette, List<Plot> plots, List<RegionDesign.View> views) {
    record Anchor(String model, float x, float z, float size, float yaw) {}
    record FlowerPatch(float x, float z, float radius, int species) {}
    record Plot(String id, String habitat, float x, float z, float rx, float rz, float spacing,
                float[][] density, List<FlowerPatch> flowers, List<Anchor> anchors) {}

    static EnvironmentArtDesign load() {
        try (var stream = EnvironmentArtDesign.class.getResourceAsStream("/region/environment-art.json")) {
            if (stream == null) throw new IllegalStateException("Missing environment art profiles");
            var root = new JsonReader().parse(stream);
            var plots = new ArrayList<Plot>();
            for (var item : root.require("plots")) {
                var center = item.require("center");
                var radii = item.require("radii");
                var map = item.require("density");
                var density = new float[map.size][];
                for (int i = 0; i < density.length; i++) density[i] = map.get(i).asFloatArray();
                var flowers = new ArrayList<FlowerPatch>();
                for (var patch : item.require("flowers")) {
                    flowers.add(new FlowerPatch(patch.getFloat(0), patch.getFloat(1), patch.getFloat(2), patch.getInt(3)));
                }
                var anchors = new ArrayList<Anchor>();
                var locations = item.get("anchors");
                if (locations != null) for (var a : locations) {
                    anchors.add(new Anchor(a.getString(0), a.getFloat(1), a.getFloat(2), a.getFloat(3), a.getFloat(4)));
                }
                plots.add(new Plot(item.getString("id"), item.getString("habitat"), center.getFloat(0), center.getFloat(1),
                    radii.getFloat(0), radii.getFloat(1), item.getFloat("spacing"), density, List.copyOf(flowers), List.copyOf(anchors)));
            }
            return new EnvironmentArtDesign(root.getLong("seed"), root.require("palette"), List.copyOf(plots),
                CliffDefinition.views(root.require("views")));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    Color color(String key) { return RegionGround.linear(palette.getString(key)); }
}
