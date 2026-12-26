package com.cdp.codpattern.app.zombies.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class FpsmToolPermissionStaticContractCompatTest {
    private static final Path TOOL_ACCESS_HELPER = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/item/tool/ToolAccessHelper.java");
    private static final Path TOOL_INTERACTION_PACKET = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/packet/ToolInteractionC2SPacket.java");
    private static final Path MAP_CREATOR_ACTION_PACKET = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/packet/MapCreatorToolActionC2SPacket.java");
    private static final Path SPAWN_POINT_ACTION_PACKET = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/packet/SpawnPointToolActionC2SPacket.java");
    private static final Path ZOMBIES_DEPLOY_ACTION_PACKET = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/packet/zombies/ZombiesDeployToolActionC2SPacket.java");
    private static final Path FPSM_EVENTS = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/FPSMEvents.java");
    private static final Path TDM_MODE_MODULE = Path.of(
            "src/main/java/com/cdp/codpattern/app/tdm/TdmModeModule.java");
    private static final Path ZOMBIES_PREVIEW_CONTRIBUTOR = Path.of(
            "src/main/java/com/cdp/codpattern/app/zombies/bootstrap/ZombiesHeldToolPreviewContributor.java");
    private static final Path MAP_CREATOR_TOOL = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/item/MapCreatorTool.java");
    private static final Path SPAWN_POINT_TOOL = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/item/SpawnPointTool.java");
    private static final Path ZOMBIES_DEPLOY_TOOL = Path.of("src/main/java/com/phasetranscrystal/fpsmatch/common/item/zombies/ZombiesDeployTool.java");
    private static final Path[] LANG_FILES = {
            Path.of("src/main/resources/assets/codpattern/lang/en_us.json"),
            Path.of("src/main/resources/assets/codpattern/lang/zh_cn.json"),
            Path.of("src/main/resources/assets/codpattern/lang/zh_tw.json"),
            Path.of("src/main/resources/assets/codpattern/lang/ja_jp.json")
    };

    private FpsmToolPermissionStaticContractCompatTest() {
    }

    public static void main(String[] args) throws IOException {
        assertZombiesActionPacketGate();
        assertToolMethodGate(ZOMBIES_DEPLOY_TOOL, "zombies deploy tool");
        assertZombiesPreviewTickGate();

        System.out.println("PASS FPSM tool permission static contract compat");
    }

    /** Audits implementation details only when the main mod checkout is explicitly supplied. */
    public static void mainSourceContracts(Path mainSourceRoot) throws IOException {
        assertHelperRequiresLevelTwoOp(mainSourceRoot);
        assertWorldInteractionPacketGate(mainSourceRoot);
        assertMainActionPacketGates(mainSourceRoot);
        assertToolMethodGate(mainSourceRoot.resolve(MAP_CREATOR_TOOL), "map creator tool");
        assertToolMethodGate(mainSourceRoot.resolve(SPAWN_POINT_TOOL), "spawn point tool");
        assertMainPreviewTickGate(mainSourceRoot);
        assertPermissionMessageLocalized(mainSourceRoot);
    }

    private static void assertHelperRequiresLevelTwoOp(Path mainSourceRoot) throws IOException {
        String helper = Files.readString(mainSourceRoot.resolve(TOOL_ACCESS_HELPER));
        requireContains(helper, "private static final int ADMIN_PERMISSION_LEVEL = 2",
                "tool permission helper must require operator level 2");
        requireContains(helper, "player.hasPermissions(ADMIN_PERMISSION_LEVEL)",
                "tool permission helper must use Minecraft operator permission checks");
        requireContains(helper, "message.fpsm.tool.admin_required",
                "tool permission helper must notify denied players");
    }

    private static void assertWorldInteractionPacketGate(Path mainSourceRoot) throws IOException {
        String packet = Files.readString(mainSourceRoot.resolve(TOOL_INTERACTION_PACKET));
        String handleBody = methodBody(packet, "public void handle");
        requireContains(handleBody, "ToolAccessHelper.ensureAdminAccess(player)",
                "world tool interaction packet must gate use behind op level 2");
        requireOrder(handleBody, "ToolAccessHelper.ensureAdminAccess(player)", "worldToolItem.handleWorldInteraction",
                "permission gate must run before dispatching world tool interaction");
    }

    private static void assertMainActionPacketGates(Path mainSourceRoot) throws IOException {
        assertPacketHandleGate(mainSourceRoot.resolve(MAP_CREATOR_ACTION_PACKET), "map creator action packet");

        String spawnPacket = Files.readString(mainSourceRoot.resolve(SPAWN_POINT_ACTION_PACKET));
        requireContains(spawnPacket, "enqueueWork(() -> process(ctx.get().getSender()))", "server processor required");
        String process = methodBody(spawnPacket, "public void process(ServerPlayer player)");
        requireOrder(process, "ToolAccessHelper.ensureAdminAccess(player)", "player.displayClientMessage",
                "legacy index packet may only direct an authorized player to the new deployment tool");
        if (process.contains("switch") || process.contains("selectedIndex"))
            throw new AssertionError("old index cannot mutate a deployment revision");
    }

    private static void assertZombiesActionPacketGate() throws IOException {
        String zombiesPacket = Files.readString(ZOMBIES_DEPLOY_ACTION_PACKET);
        assertPacketHandleGate(zombiesPacket, "zombies deploy action packet");
        requireOccurrencesAtLeast(zombiesPacket, "ToolAccessHelper.ensureAdminAccess(player)", 2,
                "zombies deploy screen send and action handling must both require op level 2");
    }

    private static void assertPacketHandleGate(Path path, String label) throws IOException {
        assertPacketHandleGate(Files.readString(path), label);
    }

    private static void assertPacketHandleGate(String source, String label) {
        String handleBody = methodBody(source, "public void handle");
        if (!handleBody.contains("ToolAccessHelper.ensureAdminAccess(player)")) {
            requireContains(handleBody, "enqueueWork(() -> process(ctx.get().getSender()))",
                    label + " must delegate to the server-side processor when its gate is extracted");
            String processBody = methodBody(source, "public void process(ServerPlayer player)");
            requireOrder(processBody, "ToolAccessHelper.ensureAdminAccess(player)", "switch (action)",
                    label + " processor must check permissions before dispatching mutations");
            return;
        }
        requireContains(handleBody, "ToolAccessHelper.ensureAdminAccess(player)",
                label + " must gate server-side mutations behind op level 2");
    }

    private static void assertToolMethodGate(Path path, String label) throws IOException {
        String source = Files.readString(path);
        String handleBody = methodBody(source, "public void handleWorldInteraction");
        requireContains(handleBody, "ToolAccessHelper.ensureAdminAccess(player)",
                label + " must reject direct world interaction without op level 2");
        String previewBody = methodBody(source, "public void syncHeldPreview");
        if (previewBody.contains("LegacyHeldPreviews.")) {
            requireContains(previewBody, ".sync(player, stack)", label + " must delegate to the preview gate");
            String delegate = Files.readString(path.resolveSibling("LegacyHeldPreviews.java"));
            previewBody = methodBody(delegate, "void sync(ServerPlayer player, ItemStack stack)");
        }
        requireContains(previewBody, "ToolAccessHelper.hasAdminAccess(player)",
                label + " preview sync must not expose editor overlays to non-ops");
    }

    private static void assertMainPreviewTickGate(Path mainSourceRoot) throws IOException {
        String events = Files.readString(mainSourceRoot.resolve(FPSM_EVENTS));
        String tdmModeModule = Files.readString(mainSourceRoot.resolve(TDM_MODE_MODULE));
        requireContains(events, "ToolAccessHelper.hasAdminAccess(player)",
                "tool preview tick must be gated behind op level 2");
        requireContains(events, "ModeHeldToolPreviewContributors.route(player, stack",
                "tool preview tick must route through installed preview contributors");
        requireContains(tdmModeModule, "MapCreatorTool.clearHeldPreview(player)",
                "map creator preview must clear for non-op players");
        requireContains(tdmModeModule, "SpawnPointTool.clearHeldPreview(player)",
                "spawn point preview must clear for non-op players");
    }

    private static void assertZombiesPreviewTickGate() throws IOException {
        String zombiesContributor = Files.readString(ZOMBIES_PREVIEW_CONTRIBUTOR);
        requireContains(zombiesContributor, "ZombiesDeployTool.clearHeldPreview(player)",
                "zombies deploy preview must clear for non-op players");
    }

    private static void assertPermissionMessageLocalized(Path mainSourceRoot) throws IOException {
        for (Path langFile : LANG_FILES) {
            requireContains(Files.readString(mainSourceRoot.resolve(langFile)), "\"message.fpsm.tool.admin_required\"",
                    "tool permission denial message must be localized in " + langFile);
        }
    }

    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            throw new AssertionError("missing method `" + signature + "`");
        }
        int open = source.indexOf('{', start);
        if (open < 0) {
            throw new AssertionError("missing method body `" + signature + "`");
        }
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open + 1, i);
                }
            }
        }
        throw new AssertionError("unterminated method `" + signature + "`");
    }

    private static void requireContains(String text, String expected, String message) {
        if (!text.contains(expected)) {
            throw new AssertionError(message + ": missing `" + expected + "`");
        }
    }

    private static void requireOrder(String text, String first, String second, String message) {
        int firstIndex = text.indexOf(first);
        int secondIndex = text.indexOf(second);
        if (firstIndex < 0 || secondIndex < 0 || firstIndex > secondIndex) {
            throw new AssertionError(message + ": expected `" + first + "` before `" + second + "`");
        }
    }

    private static void requireOccurrencesAtLeast(String text, String needle, int expectedCount, String message) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        if (count < expectedCount) {
            throw new AssertionError(message + ": found " + count + ", expected at least " + expectedCount);
        }
    }
}
