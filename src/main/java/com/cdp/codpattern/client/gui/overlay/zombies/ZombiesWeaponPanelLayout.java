package com.cdp.codpattern.client.gui.overlay.zombies;

import com.cdp.codpattern.client.gui.overlay.WeaponCardLayout;

import java.util.Optional;

/** Zombie-specific card decorations and the readability policy shared with TaCZ suppression. */
final class ZombiesWeaponPanelLayout {
    static final float RARITY_FADE_END = WeaponCardLayout.WIDTH * 0.80F;
    static final float LEVEL_X = 17.922F * WeaponCardLayout.SVG_SCALE;
    static final float LEVEL_BOTTOM = 147.0F * WeaponCardLayout.SVG_SCALE;
    private static final float LEVEL_HEIGHT_RATIO = 23.148F / 25.2F;

    private ZombiesWeaponPanelLayout() {
    }

    static Optional<WeaponCardLayout.Placement> create(int screenWidth, int screenHeight, float referenceScale,
                                                       int lineHeight, int digitAdvance, int currentDigits, int reserveDigits) {
        return WeaponCardLayout.measure(screenWidth, screenHeight, referenceScale, lineHeight, digitAdvance,
                currentDigits, reserveDigits).filter(WeaponCardLayout.Placement::readable);
    }

    static float levelScale(WeaponCardLayout.Placement card, int textWidth) {
        return Math.min(card.reserveScale() * LEVEL_HEIGHT_RATIO,
                (WeaponCardLayout.IMAGE_RIGHT - LEVEL_X - 6.0F) / Math.max(1, textWidth));
    }
}
