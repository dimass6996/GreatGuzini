package village.building.core;

import com.badlogic.gdx.utils.JsonReader;

import java.io.IOException;
import java.io.UncheckedIOException;

public record BuildingStandard(int tickMm, int majorTicks, int storeyMm, int outerMm, int partitionMm, int slabMm,
                               int doorWidthTicks, int doorHeightMm, int garageWidthTicks, int garageHeightMm,
                               int bodyWidthMm, int bodyHeightMm, int eyeMm, int stepMm, int maxFoundationMm,
                               int embedMm, int cantileverTicks, int maxRoofSpanTicks, int maxLevel, int limitTicks) {
    public static BuildingStandard load() {
        try (var stream = BuildingStandard.class.getResourceAsStream("/building-core/standard.json")) {
            if (stream == null) throw new IllegalStateException("Missing construction standard");
            var d = new JsonReader().parse(stream);
            return new BuildingStandard(d.getInt("tickMm"), d.getInt("majorTicks"), d.getInt("storeyMm"),
                d.getInt("outerMm"), d.getInt("partitionMm"), d.getInt("slabMm"), d.getInt("doorWidthTicks"),
                d.getInt("doorHeightMm"), d.getInt("garageWidthTicks"), d.getInt("garageHeightMm"), d.getInt("bodyWidthMm"),
                d.getInt("bodyHeightMm"), d.getInt("eyeMm"), d.getInt("stepMm"), d.getInt("maxFoundationMm"), d.getInt("embedMm"),
                d.getInt("cantileverTicks"), d.getInt("maxRoofSpanTicks"), d.getInt("maxLevel"), d.getInt("limitTicks"));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    public double m(int ticks) { return ticks * tickMm / 1000.0; }
    public double y(int elevationMm, int floor) { return mm(elevationMm + floor * storeyMm); }
    public double storey() { return mm(storeyMm); }
    public double clear() { return mm(storeyMm - slabMm); }
    public double halfWall(boolean exterior) { return mm(exterior ? outerMm : partitionMm) / 2; }
    public double radius() { return mm(bodyWidthMm) / 2; }
    public int tick(double metres) { return (int) Math.round(metres * 1000 / tickMm); }
    public int cell(double metres) { return (int) Math.floor(metres * 1000 / tickMm); }
    public static double mm(double value) { return value / 1000; }
}
