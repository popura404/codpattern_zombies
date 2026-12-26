package com.cdp.codpattern.client.gui.overlay.zombies;

/** Exercises the client decoder without creating a native window or modifying an active session. */
public final class ZombiesLiveHudCompatTest {
    private ZombiesLiveHudCompatTest() {}

    public static void main(String[] args) {
        String dimension = "minecraft:overworld";
        String encoded = dimension + ",-12,-9,1,2";
        var bounds = ZombiesLiveHud.parse(encoded, dimension);
        if (bounds == null || bounds.minX() != -12 || bounds.minZ() != -9 || bounds.maxX() != 1 || bounds.maxZ() != 2)
            throw new AssertionError("A block-inclusive rectangle must retain its exclusive maxima");
        if (ZombiesLiveHud.parse(encoded, "minecraft:the_nether") != null)
            throw new AssertionError("A foreign dimension cannot request the minimap");
        for (String invalid : new String[] {null, "", encoded + ",3", dimension + ",x,1,2,3",
                dimension + ",1,0,1,2", dimension + ",1,8,3,4", dimension + ",0,0,1,2147483648"}) {
            if (ZombiesLiveHud.parse(invalid, dimension) != null)
                throw new AssertionError("Invalid arena accepted: " + invalid);
        }
    }
}
