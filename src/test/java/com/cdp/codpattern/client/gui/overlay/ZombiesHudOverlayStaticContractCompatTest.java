package com.cdp.codpattern.client.gui.overlay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ZombiesHudOverlayStaticContractCompatTest {
    private static final Path OVERLAY = Path.of("src/main/java/com/cdp/codpattern/client/gui/overlay/zombies/ZombiesHudOverlay.java");
    private static final Path TACZ_SUPPRESSOR = Path.of("src/main/java/com/cdp/codpattern/event/client/zombies/ZombiesTaczHudSuppressor.java");

    private ZombiesHudOverlayStaticContractCompatTest() {
    }

    public static void main(String[] args) throws IOException {
        String overlay = Files.readString(OVERLAY).replace("\r\n", "\n");
        String suppressor = Files.readString(TACZ_SUPPRESSOR).replace("\r\n", "\n");

        requireAbsent(overlay, "hud.codpattern.zombies.combat", "zombies overlay must not render combat K/A/D text");
        requireAbsent(overlay, "renderHeldWeaponRarity", "zombies overlay must not render a separate rarity label");
        requireAbsent(overlay, "renderHeldWeaponUpgradeLevel", "zombies overlay must not render a separate upgrade label");
        requireAbsent(overlay, "HELD_RARITY_BOTTOM_MARGIN", "zombies overlay must not use the old rarity-only layout");
        requireAbsent(overlay, "renderPlayerStats", "zombies overlay must not render the bottom-right player stats panel");
        requireAbsent(overlay, "Power \"", "zombies overlay must not render the bottom-right power text");
        requireAbsent(overlay, "Buffs \"", "zombies overlay must not render the bottom-right buffs text");
        requireContains(overlay, "private static final int PLAYER_STATUS_HEALTH_BAR_WIDTH = 105;",
                "local health bar must retain its compact width");
        requireContains(overlay, "private static final int TEAMMATE_HEALTH_BAR_WIDTH = 86;",
                "teammate health bar must be about five percent shorter than 90 pixels");
        requireContains(overlay, "private static final int TEAMMATE_ROW_GAP = 2;",
                "visible teammate rows must use a compact two-pixel gap");
        requireContains(overlay, "private static final int TEAMMATE_STATUS_BOTTOM_GAP = 3;",
                "visible teammates must sit closer to the local player");
        requireContains(overlay, "renderRoomTeammateRow(graphics, font, teammate, avatarX, barX, rowY);",
                "rendered rows and soda exclusion bounds must share their vertical position");
        requireContains(overlay, "int filledWidth = Math.round(TEAMMATE_HEALTH_BAR_WIDTH * ratio);",
                "teammate health fill must use the shortened width");
        requireContains(overlay, "int filledWidth = Math.round(healthBarWidth * healthRatio);",
                "local health fill must use the shortened width");
        requireContains(overlay, "private static final int TEAMMATE_BAR_HEIGHT = 2;",
                "teammate health bar height must stay 2");
        requireContains(overlay, "ClientZombiesState.roomTeammates()",
                "teammate rows must use room teammate filtering");
        requireContains(overlay, "renderRoomTeammateStatus",
                "zombies overlay must render the room teammate status block");
        requireContains(overlay, "renderScoreLeaderboard",
                "zombies overlay must render the left-side match score leaderboard");
        requireContains(overlay, "ClientZombiesState.leaderboardRows()",
                "zombies leaderboard and settlement pages must use client result rows");
        requireContains(overlay, "LEADERBOARD_LEFT = 8",
                "leaderboard should stay anchored to the left edge like the TDM score panel");
        requireContains(overlay, "screenHeight >= 500 ? 82 : 60",
                "leaderboard should use the raised positions for tall and compact viewports");
        requireContains(overlay, "renderZombiesResultOverlay",
                "zombies overlay must render a zombies-specific settlement overlay");
        requireContains(overlay, "RESULT_PAGE_COUNT = 2",
                "zombies settlement must use two pages");
        requireContains(overlay, "renderResultSurvivalPage",
                "zombies settlement must include a survival information page");
        requireContains(overlay, "renderResultSettlementPage",
                "zombies settlement must include a score-sorted settlement page");
        requireAbsent(overlay, "renderMvpSvpPage",
                "zombies settlement must not render TDM MVP/SVP spotlight pages");
        requireAbsent(overlay, "hud.codpattern.tdm.result.mvp",
                "zombies settlement must not use TDM MVP localization");
        requireAbsent(overlay, "hud.codpattern.tdm.result.svp",
                "zombies settlement must not use TDM SVP localization");
        requireContains(overlay, "renderIntermissionWaveAnnouncement",
                "zombies overlay must render the wave-only intermission announcement");
        requireContains(overlay, "INTERMISSION_WAVE_FADE_IN_MS = 1000L",
                "intermission wave announcement should fade in over one second");
        requireContains(overlay, "INTERMISSION_WAVE_HOLD_MS = 3500L",
                "intermission wave announcement should hold for three and a half seconds");
        requireContains(overlay, "INTERMISSION_WAVE_FADE_OUT_MS = 500L",
                "intermission wave announcement should fade out over half a second");
        requireContains(overlay, "clearIntermissionWaveAnnouncement();\n            renderTopStats",
                "top-right wave stats should only return outside intermission");
        requireContains(overlay, "\"WAVE_ACTIVE\".equals(phase) || \"INTERMISSION\".equals(phase)",
                "intermission countdown phase notice should stay hidden");
        requireContains(overlay, "new GameProfile(playerId, name)",
                "teammate avatar should use a room roster identity, not a world entity lookup");
        requireContains(overlay, "getInsecureSkinLocation",
                "teammate avatar should use skin manager lookup");
        requireAbsent(overlay, "getPlayerByUUID",
                "teammate avatar must not depend on a world player entity");
        requireContains(overlay, "Integer.toString(Math.max(0, teammate.points()))",
                "teammate points should render as a bare number");
        requireContains(overlay, "Integer.toString(Math.max(0, teammate.armorLevel()))",
                "teammate armor should render as a right-aligned numeric value");
        requireContains(overlay, "renderHeldWeaponPanel",
                "zombies overlay must render one combined held weapon panel");
        requireContains(overlay, ".flatMap(data -> heldWeaponPanelLayout(minecraft.font, data,",
                "TaCZ suppression must use the same drawable layout as rendering");
        requireContains(overlay, "heldWeaponPanelLayout(font, data, screenWidth, screenHeight)",
                "card rendering must use the shared viewport and typography layout");
        requireContains(overlay, "WeaponCardLayout.ICON_X, WeaponCardLayout.ICON_Y",
                "fire-mode icon must have a stable anchor independent of ammunition text");
        requireContains(overlay, "ZombiesWeaponItemStackService.TAG_RARITY_ID",
                "held weapon panel must read the explicit zombies rarity tag");
        requireContains(overlay, "ZombiesRarityDisplay.fromRarityId(rarityId)",
                "held weapon panel must resolve supported rarity colors");
        requireContains(overlay, "drawHorizontalRarityGradient(graphics, rarityColor)",
                "held weapon panel must use its horizontal gradient renderer");
        if (overlay.indexOf("drawHorizontalRarityGradient(graphics, rarityColor)")
                >= overlay.indexOf("drawPanelTexture(graphics, data.hudTexture()")) {
            throw new AssertionError("rarity gradient must render behind the weapon texture");
        }
        requireContains(overlay, "graphics.blit(texture, 0, 0, 0, 0, 1, 1, 1, 1)",
                "panel textures must sample full UV 0..1 regardless of source resolution");
        requireContains(overlay, "graphics.pose().scale(width, height, 1)",
                "full texture must map to the layout's display size");
        requireContains(overlay, "HELD_PANEL_TEXT_ALPHA = 242",
                "ammo must retain the improved 95 percent opacity");
        requireContains(overlay, "WeaponCardLayout.IMAGE_RIGHT - iconSize",
                "fallback item must preserve the full-image right anchor");
        requireContains(overlay, "layout.currentX(font.width(data.currentAmmoText()))",
                "magazine must use the tested visible-ink right alignment");
        requireContains(overlay, "layout.reserveX(font.width(data.reserveAmmoText()))",
                "reserve must use the tested visible-ink right alignment");
        String panelTextRenderer = overlay.substring(overlay.indexOf("private static void drawScaledPanelString("),
                overlay.indexOf("private static ResourceLocation fireModeTexture("));
        requireContains(panelTextRenderer, "graphics.pose().translate(x, y, 0)",
                "panel text must use the default bitmap ink top without a vertical correction");
        requireAbsent(panelTextRenderer, "y - scale",
                "panel text must not shift ink upwards by one scaled font unit");
        requireContains(overlay, "upgradeRoman(upgradeLevel)",
                "held weapon panel must render the upgrade level as Roman numerals");
        requireContains(overlay, "static String upgradeRoman(int value)",
                "held weapon panel must expose a pure Roman numeral formatter");
        requireContains(overlay, "static String formatAmmo(int value, int digits)",
                "held weapon panel must expose a pure zero-padded ammo formatter");
        requireContains(overlay, "IGun.getMainHandFireMode",
                "held weapon panel must read the live TaCZ fire mode");
        requireContains(overlay, "fire_mode_auto.png",
                "held weapon panel must preserve the TaCZ auto fire icon");
        requireContains(overlay, "fire_mode_burst.png",
                "held weapon panel must preserve the TaCZ burst fire icon");
        requireContains(overlay, "fire_mode_semi.png",
                "held weapon panel must preserve the TaCZ semi fire icon");
        requireContains(overlay, "IGun.getIGunOrNull(stack)",
                "held weapon panel must read current magazine ammo from the live TaCZ gun");
        requireContains(overlay, "TaczClientApi.resolveReserveAmmo(stack)",
                "held weapon panel must read live TaCZ reserve ammo");
        requireContains(overlay, "TaczClientApi.getGunHudTexture(stack)",
                "held weapon panel must render the live TaCZ HUD weapon texture");
        requireContains(overlay, "public static boolean shouldReplaceTaczGunHud()",
                "TaCZ suppression must be gated by a drawable Zombies weapon panel");
        requireContains(suppressor, "tac_gun_hud_overlay",
                "Zombies HUD suppressor must target only the TaCZ gun overlay");
        requireContains(suppressor, "ZombiesHudOverlay.shouldReplaceTaczGunHud()",
                "TaCZ gun overlay suppression must use the drawable-panel predicate");
        requireContains(overlay, "renderInteractionPrompt",
                "zombies overlay must render crosshair interaction prompts");
        requireContains(overlay, "ClientModeObjectState.roomStates(roomKey)",
                "interaction prompt must use synced object state instead of a hover request packet");
        requireContains(overlay, "minecraft.hitResult instanceof BlockHitResult",
                "interaction prompt must be driven by the block under the crosshair");
        requireContains(overlay, "int targetCenterY = (screenHeight / 2 + screenHeight) / 2;",
                "interaction prompt vertical center must stay midway between screen center and bottom edge");
        requireContains(overlay, "String actionText = fit(font, line.text(), maxPromptWidth);",
                "interaction prompt must render action text on its own row");
        requireContains(overlay, "String keyText = fit(font, line.interactable() ? \"[\" + keyLabel + \"] 交互\" : \"不可交互\", maxPromptWidth);",
                "interaction prompt must render key/status text on a second row");
        requireContains(overlay, "int totalHeight = font.lineHeight * 2 + 3;",
                "interaction prompt must reserve two text rows");
        requireContains(overlay, "graphics.drawString(font, actionText, x, y, line.color(), true);",
                "interaction prompt must render per-state action text colors");
        requireContains(overlay, "graphics.drawString(font, keyText, x, y + font.lineHeight + 3,",
                "interaction prompt must render key/status text below the action row");
        requireContains(overlay, "pricesByWeaponLevel",
                "ammo prompt must use synced level prices rather than a minimum fallback cost");
        requireContains(overlay, "ZombiesWeaponItemStackService.TAG_WEAPON_LEVEL",
                "ammo prompt must compute exact price from the held zombies weapon level");
        String promptData = section(overlay, "    private static Optional<HeldWeaponPromptData> heldWeaponPromptData(",
                "    /** Returns whether the same layout used by the renderer is drawable now. */");
        requireContains(promptData, "ZombiesBaseGunAmmoService.readReserve(stack)",
                "transaction prompts must observe the actual base-gun reserve");
        requireContains(promptData, "reserve.status()", "prompt data must distinguish invalid/missing reserve from valid zero capacity");
        requireContains(promptData, "reserve.valid() ? reserve.current() : 0", "invalid reserve cannot reuse cached values");
        requireContains(promptData, "reserve.valid() ? reserve.maximum() : 0", "invalid capacity cannot reuse cached values");
        requireAbsent(promptData, "TAG_RESERVE_AMMO", "management tags are not an ammunition source");
        requireAbsent(promptData, "TAG_MAX_RESERVE_AMMO", "management tags are not a reserve-capacity source");
        requireAbsent(promptData, "resolveReserveAmmo", "transaction prompts must not read the active alternate mode");
        requireAbsent(promptData, "resolveMaxReserveAmmo", "transaction prompts must not read the active alternate mode capacity");
        String ammoPrompt = section(overlay, "    private static Optional<InteractionPromptLine> ammoBoxPrompt(",
                "    private static Optional<InteractionPromptLine> armorStationPrompt(");
        requireContains(ammoPrompt, "data.reserveStatus() != ZombiesBaseGunAmmoService.ReserveStatus.VALID",
                "unavailable base ammunition disables only the ammo transaction prompt");
        requireContains(ammoPrompt, "data.maxReserveAmmo() == 0", "valid zero capacity has its own disabled state");
        requireContains(ammoPrompt, "data.reserveAmmo() >= data.maxReserveAmmo()", "full uses the actual base reserve");
        requireContains(ammoPrompt, "hud.codpattern.zombies.ammo.base_reserve_unavailable", "unavailable data is localized");
        requireContains(ammoPrompt, "hud.codpattern.zombies.ammo.no_reserve_capacity", "zero capacity is localized");
        requireContains(ammoPrompt, "hud.codpattern.zombies.ammo.already_full", "full base reserve is localized");
        requireContains(ammoPrompt, "hud.codpattern.zombies.ammo.refill_price", "price describes a base-reserve refill");
        requireOrder(ammoPrompt, "data.reserveStatus()", "data.maxReserveAmmo() == 0", "invalid data must not look like zero capacity");
        requireOrder(ammoPrompt, "data.maxReserveAmmo() == 0", "data.reserveAmmo() >= data.maxReserveAmmo()",
                "zero capacity must not look like a full usable reserve");
        requireOrder(ammoPrompt, "data.reserveAmmo() >= data.maxReserveAmmo()", "ammoCost(payload, data.weaponLevel())",
                "unavailable/full states do not offer a purchase price");
        String ultimatePrompt = section(overlay, "    private static Optional<InteractionPromptLine> ultimateMachinePrompt(",
                "    private static Optional<InteractionPromptLine> barrierPrompt(");
        requireAbsent(ultimatePrompt, "reserveStatus", "unavailable ammunition does not disable metadata upgrades");
        requireAbsent(ultimatePrompt, "maxReserveAmmo", "capacity does not control upgrade availability");
        String shootingPanel = section(overlay, "    private static Optional<HeldWeaponPanelData> heldWeaponPanelData(",
                "    static String upgradeRoman(");
        requireContains(shootingPanel, "gun.getCurrentAmmoCount(stack)", "shooting panel keeps current-mode magazine");
        requireContains(shootingPanel, "resolveMagazineAmmo(stack)", "shooting panel keeps current-mode capacity");
        requireContains(shootingPanel, "TaczClientApi.resolveReserveAmmo(stack)", "shooting panel keeps current-mode reserve");
        requireContains(shootingPanel, "TaczClientApi.getGunHudTexture(stack)", "shooting panel keeps current-mode icon");
        requireContains(shootingPanel, "IGun.getMainHandFireMode", "shooting panel keeps current-mode fire mode");
        requireAbsent(shootingPanel, "ZombiesBaseGunAmmoService", "shooting panel must not combine base reserve with alternate magazine");
        requireContains(overlay, "ultimateMachinePrompt",
                "interaction prompt must include ultimate machines");
        requireContains(overlay, "sodaMachinePrompt",
                "interaction prompt must include soda machines");
        requireContains(overlay, "ZOMBIES_SODA_MACHINE_BOX",
                "soda machine prompt must recognize the registered soda machine box block");
        requireContains(overlay, "return new InteractionPromptLine(text + \"（需要电源）\", false, false, TEXT_DANGER);",
                "power-gated box-style prompts must render missing-power text in red");
        requireContains(overlay, "ZombiesWeaponItemStackService.TAG_UPGRADE_LEVEL",
                "ultimate machine prompt must read the held zombies weapon upgrade level");
        requireContains(overlay, "ZOMBIES_ULTIMATE_MACHINE_BOX",
                "ultimate machine prompt must recognize the registered ultimate machine box block");
        requireContains(overlay, "minecraft.options.keyUse",
                "interaction prompt must show the user's current use-key binding");
        requireContains(overlay, "InteractKey.INTERACT_KEY",
                "interaction prompt must switch to the TaCZ interact key while a TaCZ gun is held");
        requireContains(overlay, "TaczClientApi.isGun(mainHand) && isTaczInteractKeyPromptObjectType(type)",
                "box prompts must use TaCZ interact-key labeling only for held TaCZ guns");
        requireContains(overlay, "barrierPrompt",
                "interaction prompt must include barriers");
        requireContains(overlay, "case \"barrier\" -> barrierPrompt(payload, taczInteractKey);",
                "barrier prompt must use TaCZ interact-key labeling while a TaCZ gun is held");
        requireContains(overlay, "return \"barrier\".equals(type)",
                "barriers must be part of the TaCZ interact-key prompt object set");
        requireContains(overlay, "ZOMBIES_PLAYER_BARRIER",
                "barrier prompt must recognize runtime barrier blocks under the crosshair");
        requireContains(overlay, "barrierContains",
                "barrier prompt must match runtime barrier area cells without a hover request packet");
        requireContains(overlay, "areaFromX",
                "barrier prompt must use synced barrier area endpoints");
        requireContains(overlay, "ZombiesObjectStateKeys.PAYLOAD_REQUIRED_ITEM",
                "barrier prompt must read the synced required item");
        requireContains(overlay, "ZombiesRequiredItem.inventoryContains(player.getInventory(), requiredItem)",
                "barrier prompt must predict ownership from all client inventory slots");
        requireContains(overlay, "hud.codpattern.zombies.barrier.required_item_owned",
                "owned required items must use the localized HUD state");
        requireContains(overlay, "hud.codpattern.zombies.barrier.required_item_missing",
                "missing required items must use the localized HUD state");
        requireContains(overlay, "owned ? TEXT_OK : TEXT_DANGER",
                "owned and missing required item states must render green and red");

        System.out.println("PASS zombies HUD overlay static contract compat");
    }

    private static String section(String source, String start, String end) {
        int begin = source.indexOf(start);
        int finish = source.indexOf(end, begin + start.length());
        if (begin < 0 || finish <= begin) {
            throw new AssertionError("Expected HUD section: " + start);
        }
        return source.substring(begin, finish);
    }

    private static void requireOrder(String source, String first, String second, String message) {
        if (source.indexOf(first) < 0 || source.indexOf(second) <= source.indexOf(first)) {
            throw new AssertionError(message);
        }
    }

    private static void requireContains(String text, String expected, String message) {
        if (!text.contains(expected)) {
            throw new AssertionError(message + ": missing `" + expected + "`");
        }
    }

    private static void requireAbsent(String text, String unexpected, String message) {
        if (text.contains(unexpected)) {
            throw new AssertionError(message + ": found `" + unexpected + "`");
        }
    }
}
