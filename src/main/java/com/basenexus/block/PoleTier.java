package com.basenexus.block;

/**
 * Tiers of overhead power poles / transmission towers in BaseNexus.
 */
public enum PoleTier {
    LV("power_pole_wooden", "block.basenexus.power_pole_wooden", 16.0D, 16_000, 1_500, 0, 4, 0, 4.75D, false),
    MV("power_relay_pole", "block.basenexus.power_relay_pole", 32.0D, 64_000, 8_000, 0, 7, 0, 7.75D, false),
    HV("hv_transmission_tower", "block.basenexus.hv_transmission_tower", 64.0D, 256_000, 32_000, 1, 13, 1, 13.5D, true);

    public final String id;
    public final String defaultDisplayName;
    public final double wireRange;
    public final int capacity;
    public final int throughput;
    public final int baseRadiusXZ;
    public final int maxYOffset;
    public final int baseHeightMaxY;
    public final double fallbackAnchorY;
    public final boolean dualAnchor;

    PoleTier(String id, String defaultDisplayName, double wireRange, int capacity, int throughput,
             int baseRadiusXZ, int maxYOffset, int baseHeightMaxY, double fallbackAnchorY, boolean dualAnchor) {
        this.id = id;
        this.defaultDisplayName = defaultDisplayName;
        this.wireRange = wireRange;
        this.capacity = capacity;
        this.throughput = throughput;
        this.baseRadiusXZ = baseRadiusXZ;
        this.maxYOffset = maxYOffset;
        this.baseHeightMaxY = baseHeightMaxY;
        this.fallbackAnchorY = fallbackAnchorY;
        this.dualAnchor = dualAnchor;
    }
}
