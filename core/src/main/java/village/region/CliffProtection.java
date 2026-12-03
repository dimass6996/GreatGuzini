package village.region;

final class CliffProtection {
    private final RegionDesign region;
    private final RegionNetwork network;
    private final CliffDefinition.Protection rule;

    CliffProtection(RegionDesign region, RegionNetwork network, CliffDefinition.Protection rule) {
        this.region = region;
        this.network = network;
        this.rule = rule;
    }

    /** Positive outside protected roads, waterways, building sites and the bridge corridors. */
    float clearance(float x, float z) {
        float safe = Math.min(network.roadsAt.edgeDistance(x, z) - rule.road(),
            network.waterAt.edgeDistance(x, z) - rule.bank());
        safe = Math.min(safe, RegionGround.polygonDistance(region.bay().outline(), x, z) - rule.bank());
        for (var plot : region.plots()) safe = Math.min(safe, RegionGround.areaDistance(plot.area(), x, z) - rule.structure());
        for (var site : region.sites()) safe = Math.min(safe, RegionGround.areaDistance(site.area(), x, z) - rule.structure());
        return safe;
    }

    float blend(float x, float z) { return RegionGround.smooth(0, rule.fade(), clearance(x, z)); }
}
