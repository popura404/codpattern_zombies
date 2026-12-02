package com.cdp.codpattern.client.gui.overlay.zombies;

import com.cdp.codpattern.client.gui.overlay.WeaponCardLayout;

/** Geometry checks need no Minecraft bootstrap or graphics context. */
public final class ZombiesWeaponPanelLayoutCompatTest {
    public static void main(String[] args) {
        near(WeaponCardLayout.WIDTH, 246, "card width must not grow");
        near(WeaponCardLayout.HEIGHT, 156.0F * 240 / 586, "card height must not grow");
        near(WeaponCardLayout.IMAGE_X + WeaponCardLayout.IMAGE_WIDTH,
                384.0F * 240 / 586, "full-image right edge moved");
        near(WeaponCardLayout.IMAGE_Y + WeaponCardLayout.IMAGE_HEIGHT / 2,
                77.0F * 240 / 586, "full-image vertical center moved");
        near(WeaponCardLayout.IMAGE_WIDTH / WeaponCardLayout.IMAGE_HEIGHT,
                3, "gun image aspect ratio changed");
        near(WeaponCardLayout.IMAGE_WIDTH / (384.0F * 240 / 586),
                0.94F, "gun image should shrink by 6 percent");
        require(WeaponCardLayout.IMAGE_X > WeaponCardLayout.BORDER_WIDTH,
                "gun image must leave space after the left bar");
        require(WeaponCardLayout.ICON_X >= WeaponCardLayout.IMAGE_RIGHT,
                "mode icon overlaps gun image");
        near(WeaponCardLayout.ICON_X + WeaponCardLayout.ICON_SIZE
                        + WeaponCardLayout.RESERVE_ICON_GAP,
                WeaponCardLayout.RESERVE_LEFT, "mode icon gap does not match reserved field");
        near(ZombiesWeaponPanelLayout.RARITY_FADE_END / WeaponCardLayout.WIDTH,
                0.80F, "rarity must fade before the right edge");
        for (int width : new int[]{800, 1024, 1280, 1920, 2560, 3840}) {
            int height = width * 9 / 16;
            Float physicalWidth = null;
            for (int guiScale = 1; guiScale <= 4; guiScale++) {
                int guiWidth = width / guiScale;
                int guiHeight = height / guiScale;
                var layout = ZombiesWeaponPanelLayout.create(guiWidth, guiHeight, 2.0F / guiScale,
                        9, 6, 3, 4).orElseThrow();
                float cardWidth = WeaponCardLayout.WIDTH * layout.scale();
                float cardHeight = WeaponCardLayout.HEIGHT * layout.scale();
                require(cardWidth <= guiWidth * 0.30F + 0.01F, "card exceeds 30% viewport width");
                require(cardHeight <= guiHeight * 0.20F + 0.01F, "card exceeds 20% viewport height");
                require(layout.left() >= 0 && layout.top() >= 0, "card outside viewport");
                require(layout.left() + cardWidth <= guiWidth, "card exceeds right edge");
                require(layout.top() + cardHeight <= guiHeight, "card exceeds bottom edge");
                checkAmmoBounds(layout, 3, 4, 6);
                if (physicalWidth != null) {
                    require(Math.abs(cardWidth * guiScale - physicalWidth) < 1.0F,
                            "GUI scale changes physical card size");
                }
                physicalWidth = cardWidth * guiScale;
            }
        }
        var normal = ZombiesWeaponPanelLayout.create(1920, 1080, 2, 9, 6, 3, 4).orElseThrow();
        near(normal.glyphHeight() * normal.currentScale(), 67.2F * 240 / 586,
                "normal magazine is unnecessarily shrunk");
        near(WeaponCardLayout.AMMO_RIGHT - 4 * 6 * normal.reserveScale(),
                WeaponCardLayout.RESERVE_LEFT, "normal reserve does not fill reserved field");
        for (int digits = 4; digits <= 10; digits++) {
            var overflow = ZombiesWeaponPanelLayout.create(1920, 1080, 2, 9, 6,
                    digits, digits).orElseThrow();
            checkAmmoBounds(overflow, digits, digits, 6);
            require(overflow.currentScale() <= normal.currentScale(), "overflow enlarged digits");
        }
        // Wider resource-pack digits must fit as one group, preserving the hierarchy.
        var wideFont = ZombiesWeaponPanelLayout.create(1920, 1080, 2, 12, 10, 3, 4).orElseThrow();
        checkAmmoBounds(wideFont, 3, 4, 10);
        require(ZombiesWeaponPanelLayout.create(200, 100, 2, 9, 6, 3, 4).isEmpty(),
                "unreadable viewport must leave TaCZ available");
        require(ZombiesWeaponPanelLayout.create(1280, 720, 2, 9, 6, 10, 10).isEmpty(),
                "unreadable long ammo must leave TaCZ available");
        for (float scale : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY}) {
            require(ZombiesWeaponPanelLayout.create(1920, 1080, scale, 9, 6, 3, 4).isEmpty(),
                    "invalid scale must not render");
        }
        System.out.println("PASS zombies weapon panel layout: compact viewports, GUI scales, ink alignment, 8:3 ratio, overflow and fallback");
    }

    private static void checkAmmoBounds(WeaponCardLayout.Placement layout,
                                         int currentDigits, int reserveDigits, int advance) {
        near(layout.currentScale() / layout.reserveScale(), 8.0F / 3, "ammo height ratio");
        float currentLeft = layout.currentX(currentDigits * advance);
        float reserveLeft = layout.reserveX(reserveDigits * advance);
        require(currentLeft >= WeaponCardLayout.AMMO_LEFT - 0.01F, "magazine overlaps gun");
        require(reserveLeft >= WeaponCardLayout.RESERVE_LEFT - 0.01F, "reserve overlaps icon");
        require(WeaponCardLayout.CURRENT_Y + layout.glyphHeight() * layout.currentScale()
                        < layout.reserveY(), "ammo rows overlap");
        near(layout.reserveY() + layout.glyphHeight() * layout.reserveScale() / 2,
                WeaponCardLayout.ICON_Y + WeaponCardLayout.ICON_SIZE / 2,
                "reserve is not centered with mode icon");
        float longLevelScale = ZombiesWeaponPanelLayout.levelScale(layout, 2000);
        require(ZombiesWeaponPanelLayout.LEVEL_X + 2000 * longLevelScale
                < WeaponCardLayout.IMAGE_RIGHT, "long level overlaps ammo region");
        if (advance == 6) {
            checkDefaultDigitInkBounds(layout, currentDigits, reserveDigits);
        }
    }

    private static void checkDefaultDigitInkBounds(WeaponCardLayout.Placement layout,
                                                   int currentDigits, int reserveDigits) {
        // Fixture verified against Minecraft 1.20.1 ascii.png and BitmapProvider:
        // all digits 0..9 have ink [0,5) x [0,7), advance 6, and drawString top offset 0.
        float currentInkWidth = (currentDigits - 1) * 6 + 5;
        float reserveInkWidth = (reserveDigits - 1) * 6 + 5;
        float currentRight = layout.currentX(currentDigits * 6) + currentInkWidth * layout.currentScale();
        float reserveRight = layout.reserveX(reserveDigits * 6) + reserveInkWidth * layout.reserveScale();
        near(currentRight, WeaponCardLayout.AMMO_RIGHT, "magazine ink right edge misses anchor");
        near(reserveRight, currentRight, "magazine and reserve ink right edges differ");
        near(layout.reserveY() + 7 * layout.reserveScale() / 2,
                WeaponCardLayout.ICON_Y + WeaponCardLayout.ICON_SIZE / 2,
                "reserve ink is not vertically centered with mode icon");
        require(WeaponCardLayout.CURRENT_Y + 7 * layout.currentScale() < layout.reserveY(),
                "actual digit ink rows overlap");
        require(layout.reserveY() + 7 * layout.reserveScale() + 0.5F < WeaponCardLayout.HEIGHT,
                "reserve ink or shadow exceeds card bottom");
    }

    private static void near(float actual, float expected, String message) {
        require(Math.abs(actual - expected) < 0.001F, message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
