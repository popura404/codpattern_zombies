package com.phasetranscrystal.fpsmatch.common.packet.zombies;

import com.cdp.codpattern.app.zombies.deploy.ZombiesDeployDraft;
import com.cdp.codpattern.app.zombies.deploy.ZombiesDeployServiceResult;
import com.cdp.codpattern.app.zombies.deploy.ZombiesDeploySnapshot;
import com.cdp.codpattern.app.zombies.deploy.ZombiesDeployToolService;
import com.phasetranscrystal.fpsmatch.FPSMatch;
import com.phasetranscrystal.fpsmatch.common.item.zombies.ZombiesDeployTool;
import com.phasetranscrystal.fpsmatch.common.item.tool.ToolAccessHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

public class ZombiesDeployToolActionC2SPacket {
    public enum Action {
        REFRESH,
        SAVE_SELECTIONS,
        SAVE_DRAFT,
        DISCARD_DRAFT,
        UNDO_LAST,
        SELECT_MAP,
        SELECT_OBJECT_TYPE,
        SELECT_OBJECT,
        SET_FIELD,
        ADD_OBJECT,
        UPDATE_OBJECT,
        DUPLICATE_OBJECT,
        DELETE_OBJECT,
        VALIDATE_MAP,
        SELECT_WORKSPACE_STAGE,
        CREATE_MAP,
        JUMP_TO_ISSUE,
        JUMP_TO_ISSUE_TARGET,
        REDO_LAST
    }

    private final Action action;
    private final ZombiesDeployDraft draft;
    private final String fieldKey;
    private final String fieldValue;
    private final String issueWorkflowStep;
    private final String issueObjectType;
    private final int issueTargetIndex;
    private final boolean issueMapStage;
    private final int expectedRevision;
    private final long requestId;

    public ZombiesDeployToolActionC2SPacket(Action action, ZombiesDeployDraft draft) {
        this(action, draft, "", "", "", "", -1, false, -1);
    }

    public ZombiesDeployToolActionC2SPacket(Action action, ZombiesDeployDraft draft, String fieldKey, String fieldValue) {
        this(action, draft, fieldKey, fieldValue, "", "", -1, false, -1);
    }

    public ZombiesDeployToolActionC2SPacket(Action action, ZombiesDeployDraft draft, int expectedRevision) {
        this(action, draft, "", "", "", "", -1, false, expectedRevision);
    }

    public ZombiesDeployToolActionC2SPacket(Action action, ZombiesDeployDraft draft, long requestId) {
        this(action, draft, "", "", "", "", -1, false, -1, requestId);
    }

    public ZombiesDeployToolActionC2SPacket(
            Action action,
            ZombiesDeployDraft draft,
            String fieldKey,
            String fieldValue,
            String issueWorkflowStep,
            String issueObjectType,
            int issueTargetIndex,
            boolean issueMapStage
    ) {
        this(action, draft, fieldKey, fieldValue, issueWorkflowStep, issueObjectType, issueTargetIndex, issueMapStage, -1);
    }

    public ZombiesDeployToolActionC2SPacket(
            Action action,
            ZombiesDeployDraft draft,
            String fieldKey,
            String fieldValue,
            String issueWorkflowStep,
            String issueObjectType,
            int issueTargetIndex,
            boolean issueMapStage,
            int expectedRevision
    ) {
        this(action, draft, fieldKey, fieldValue, issueWorkflowStep, issueObjectType,
                issueTargetIndex, issueMapStage, expectedRevision, -1L);
    }

    public ZombiesDeployToolActionC2SPacket(Action action, ZombiesDeployDraft draft, int expectedRevision, long requestId) {
        this(action, draft, "", "", "", "", -1, false, expectedRevision, requestId);
    }

    private ZombiesDeployToolActionC2SPacket(
            Action action, ZombiesDeployDraft draft, String fieldKey, String fieldValue,
            String issueWorkflowStep, String issueObjectType, int issueTargetIndex,
            boolean issueMapStage, int expectedRevision, long requestId
    ) {
        this.action = action == null ? Action.REFRESH : action;
        this.draft = draft == null ? ZombiesDeployDraft.empty() : draft;
        this.fieldKey = fieldKey == null ? "" : fieldKey;
        this.fieldValue = fieldValue == null ? "" : fieldValue;
        this.issueWorkflowStep = issueWorkflowStep == null ? "" : issueWorkflowStep;
        this.issueObjectType = issueObjectType == null ? "" : issueObjectType;
        this.issueTargetIndex = Math.max(-1, issueTargetIndex);
        this.issueMapStage = issueMapStage;
        this.expectedRevision = expectedRevision;
        this.requestId = requestId;
    }

    public long requestId() {
        return requestId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeEnum(action);
        buf.writeUtf(draft.workspaceStage());
        buf.writeUtf(draft.workflowStep());
        buf.writeUtf(draft.selectedMap());
        buf.writeUtf(draft.draftMapName());
        writeNullableBlockPos(buf, draft.mapPos1());
        writeNullableBlockPos(buf, draft.mapPos2());
        buf.writeUtf(draft.objectType());
        buf.writeUtf(draft.capturePreset());
        buf.writeVarInt(draft.selectedIndex());
        buf.writeUtf(draft.validationView());
        buf.writeVarInt(draft.fields().size());
        draft.fields().forEach((key, value) -> {
            buf.writeUtf(key);
            buf.writeUtf(value);
        });
        buf.writeUtf(fieldKey);
        buf.writeUtf(fieldValue);
        buf.writeUtf(issueWorkflowStep);
        buf.writeUtf(issueObjectType);
        buf.writeVarInt(issueTargetIndex);
        buf.writeBoolean(issueMapStage);
        buf.writeVarInt(expectedRevision);
        buf.writeLong(requestId);
    }

    public static ZombiesDeployToolActionC2SPacket decode(FriendlyByteBuf buf) {
        Action action = buf.readEnum(Action.class);
        String workspaceStage = buf.readUtf();
        String workflowStep = buf.readUtf();
        String selectedMap = buf.readUtf();
        String draftMapName = buf.readUtf();
        BlockPos mapPos1 = readNullableBlockPos(buf);
        BlockPos mapPos2 = readNullableBlockPos(buf);
        String objectType = buf.readUtf();
        String capturePreset = buf.readUtf();
        int selectedIndex = buf.readVarInt();
        String validationView = buf.readUtf();
        int fieldCount = buf.readVarInt();
        if (fieldCount < 0 || fieldCount > 128 || buf.readableBytes() > 262144)
            throw new IllegalArgumentException("Oversized Zombies tool submission");
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < fieldCount; i++) {
            fields.put(buf.readUtf(), buf.readUtf());
        }
        return new ZombiesDeployToolActionC2SPacket(
                action,
                new ZombiesDeployDraft(
                        workspaceStage,
                        workflowStep,
                        selectedMap,
                        draftMapName,
                        mapPos1,
                        mapPos2,
                        objectType,
                        capturePreset,
                        selectedIndex,
                        validationView,
                        fields),
                buf.readUtf(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readUtf(),
                buf.readVarInt(),
                buf.readBoolean(),
                buf.readVarInt(),
                buf.readLong());
    }

    public static void sendScreen(ServerPlayer player, ItemStack stack, ZombiesDeployDraft request) {
        if (player == null || stack == null || !(stack.getItem() instanceof ZombiesDeployTool)) {
            return;
        }
        if (!ToolAccessHelper.ensureAdminAccess(player)) {
            return;
        }
        ZombiesDeployServiceResult<ZombiesDeploySnapshot> result = ZombiesDeployToolService.instance().snapshot(
                player,
                stack,
                request,
                "message.codpattern.zombies.deploy.opened",
                "ok",
                "");
        result.value().ifPresent(snapshot -> FPSMatch.sendToPlayer(player, new OpenZombiesDeployToolScreenS2CPacket(snapshot)));
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null) {
                return;
            }
            ItemStack stack = player.getMainHandItem();
            if (!(stack.getItem() instanceof ZombiesDeployTool)) {
                return;
            }
            if (!ToolAccessHelper.ensureAdminAccess(player)) {
                return;
            }
            var service = ZombiesDeployToolService.instance();
            if (service.pending(player)) return;
            if ((action == Action.SAVE_DRAFT || action == Action.CREATE_MAP)
                    && com.cdp.codpattern.app.zombies.ZombiesModeModule.INSTANCE.deploymentTool() != null) {
                var immediate = service.submit(player, stack, draft, action == Action.CREATE_MAP,
                        result -> reply(player,result));
                reply(player,immediate);
                return;
            }
            ZombiesDeployServiceResult<ZombiesDeploySnapshot> result = dispatch(player, stack);
            // Only sendScreen opens the editor; delayed action replies must not reopen it.
            boolean openScreen = false;
            result.value().ifPresent(snapshot -> FPSMatch.sendToPlayer(player, new OpenZombiesDeployToolScreenS2CPacket(snapshot, openScreen, action, requestId)));

        });
        ctx.get().setPacketHandled(true);
    }

    private void reply(ServerPlayer player,ZombiesDeployServiceResult<ZombiesDeploySnapshot> result) {
        result.value().ifPresent(snapshot -> FPSMatch.sendToPlayer(player,
                new OpenZombiesDeployToolScreenS2CPacket(snapshot, false, action, requestId)));
    }

    private ZombiesDeployServiceResult<ZombiesDeploySnapshot> dispatch(ServerPlayer player, ItemStack stack) {
        ZombiesDeployToolService service = ZombiesDeployToolService.instance();
        return switch (action) {
            case REFRESH, SELECT_MAP, SELECT_OBJECT -> service.snapshot(
                    player,
                    stack,
                    draft,
                    "message.codpattern.zombies.deploy.refreshed",
                    "ok",
                    "");
            case SELECT_OBJECT_TYPE -> service.selectObjectType(player, stack, draft);
            case SAVE_SELECTIONS -> service.saveSelections(player, stack, draft);
            case SAVE_DRAFT -> service.saveDraft(player, stack, draft);
            case DISCARD_DRAFT -> service.discardDraft(player, stack, draft);
            case UNDO_LAST -> service.undoLast(player, stack, draft, expectedRevision);
            case REDO_LAST -> service.redoLast(player, stack, draft, expectedRevision);
            case SET_FIELD -> service.setField(player, stack, draft, fieldKey, fieldValue);
            case ADD_OBJECT -> service.addObject(player, stack, draft);
            case UPDATE_OBJECT -> service.updateObject(player, stack, draft);
            case DUPLICATE_OBJECT -> service.duplicateObject(player, stack, draft);
            case DELETE_OBJECT -> service.deleteObject(player, stack, draft);
            case VALIDATE_MAP -> service.validateMap(player, stack, draft);
            case SELECT_WORKSPACE_STAGE -> service.selectWorkspaceStage(player, stack, draft);
            case CREATE_MAP -> service.createMap(player, stack, draft);
            case JUMP_TO_ISSUE -> service.jumpToIssue(player, stack, draft, fieldKey, fieldValue);
            case JUMP_TO_ISSUE_TARGET -> service.jumpToIssueTarget(
                    player,
                    stack,
                    draft,
                    fieldKey,
                    fieldValue,
                    issueWorkflowStep,
                    issueObjectType,
                    issueTargetIndex,
                    issueMapStage);
        };
    }

    private static void writeNullableBlockPos(FriendlyByteBuf buf, BlockPos pos) {
        buf.writeBoolean(pos != null);
        if (pos != null) {
            buf.writeBlockPos(pos);
        }
    }

    private static BlockPos readNullableBlockPos(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readBlockPos() : null;
    }
}
