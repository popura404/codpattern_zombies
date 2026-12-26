package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.DeploymentCreation;
import com.cdp.codpattern.app.match.deployment.DeploymentPicking;
import com.cdp.codpattern.app.match.deployment.DeploymentResult;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Key;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.app.zombies.deploy.ZombiesDeployDraft;
import com.cdp.codpattern.app.zombies.deploy.ZombiesToolBridge;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import com.phasetranscrystal.fpsmatch.common.item.tool.ToolInteractionHit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.function.Consumer;

import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeployment.SCHEMA;
import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeployment.TOOL;

enum ZombiesBoundTool implements ZombiesToolBridge {
    INSTANCE;

    private record Corners(ItemStack stack, String dimension, DeploymentPicking.Hit first, DeploymentPicking.Hit second) {}
    private final Map<ServerPlayer,Corners> corners = new WeakHashMap<>();

    @Override public void clear(ServerPlayer player) { corners.remove(player); }

    @Override public BlockPos capture(ServerPlayer player, ItemStack stack, ToolInteractionHit raw, boolean first) {
        var hit = DeploymentPicking.trace(player.serverLevel(),player.getEyePosition(),player.getLookAngle());
        if (!hit.valid() || !hit.block().equals(raw.clickedBlockPos()) || hit.face() != raw.clickedFace()
                || !DeploymentPicking.verify(player,hit,false).isEmpty()) return null;
        var previous = corners.get(player);
        var dimension = player.serverLevel().dimension().location().toString();
        if (previous == null || previous.stack() != stack || !dimension.equals(previous.dimension()))
            previous = new Corners(stack,dimension,null,null);
        corners.put(player,new Corners(stack,dimension,first ? hit : previous.first(), first ? previous.second() : hit));
        return hit.block();
    }

    @Override public String create(ServerPlayer player, ItemStack stack, ZombiesDeployDraft draft, Consumer<String> done) {
        var selected = corners.get(player);
        if (selected == null || selected.stack() != stack || selected.first()==null || selected.second()==null
                || !selected.dimension().equals(player.serverLevel().dimension().location().toString())
                || !selected.first().block().equals(draft.mapPos1()) || !selected.second().block().equals(draft.mapPos2()))
            return "capture";
        var request = new DeploymentCreation("zombies",draft.draftMapName().trim(),selected.first(),selected.second(),null,null);
        String error = request.validate();
        if (!error.isEmpty()) return error;
        return withTool(player, done, (handle, complete) ->
                status(DeploymentAccess.create(player,handle,UUID.randomUUID(),request,receipt -> {
                    if (receipt.success()) corners.remove(player);
                    complete.accept(status(receipt));
                })));
    }

    private String status(DeploymentResult result) { return result.success() ? "" : result.error(); }

    @Override public String save(ServerPlayer player, ZombiesMap map, String revision, ZombiesMapObjects objects,
                                 List<Integer> survivorIndices, Consumer<String> done) {
        return withTool(player,done,(handle,complete) ->
                commit(player,map,revision,objects,survivorIndices,handle,complete));
    }

    private static void close(ServerPlayer player, DeploymentAccess.Handle handle) {
        try { DeploymentAccess.close(player,handle); }
        catch (SecurityException expired) { /* Tool was already replaced. */ }
    }

    private static String withTool(ServerPlayer player, Consumer<String> done,
            java.util.function.BiFunction<DeploymentAccess.Handle, Consumer<String>, String> action) {
        var handle = DeploymentAccess.open(player,TOOL,InteractionHand.MAIN_HAND).orElse(null);
        if (handle == null) return "denied";
        boolean queued = false;
        try {
            String status = action.apply(handle,result -> {
                close(player,handle);
                done.accept(result);
            });
            queued = "queued".equals(status);
            return status;
        } finally {
            if (!queued) close(player,handle);
        }
    }

    private String commit(ServerPlayer player, ZombiesMap map, String revision, ZombiesMapObjects objects,
                          List<Integer> survivorIndices, DeploymentAccess.Handle handle, Consumer<String> done) {
        if (objects.barriers().stream().anyMatch(b -> !b.blocksPlayersOnly())) return "invalid_target";
        var room = RoomId.of("zombies",map.getMapName());
        var view = DeploymentAccess.read(player,handle,room);
        if (!view.blocked().isEmpty()) return view.blocked();
        if (!view.revision().equals(revision)) return "stale";
        var source = ZombiesMapData.mapToData(map);
        var changed = new MapData(source.schemaVersion(),source.gameType(),source.mapName(),source.levelName(),
                source.areaData(),source.endtp(),objects);
        var encoded = MapDefinitionCodec.encode(MapData.CODEC, changed);
        // Only server-resolved native objects are projected. Check dimension and bounds before asking for proofs.
        for (var layer : SCHEMA.layers())
            for (var row : com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesDefinitionPolicy.records(encoded,layer.id()))
                if (!row.get("dimension").getAsString().equals(view.dimension())) return "wrong_dimension";
        var elements = new LinkedHashMap<String,Element>();
        int index = 0;
        for (Element e : ZombiesEdit.read(encoded,revision)) {
            if (e.layer().equals("initialSpawns")) {
                int slot = survivorIndices.get(index++);
                String id = slot < 0 ? UUID.randomUUID().toString() : ZombiesEdit.survivor(revision,slot);
                e = new Element(id,e.layer(),e.scope(),e.anchors(),e.yaw(),e.pitch(),e.fields());
            }
            if (elements.put(e.id(),e) != null) return "invalid_target";
            for (BlockPos pos : e.anchors().values())
                if (!map.getMapArea().getBlockInclusiveAABB().contains(pos.getCenter())) return "outside_range";
        }
        var edits = new ArrayList<Edit>();
        for (var old : view.elements()) {
            var key = Key.of(SCHEMA.layer(old.layer()),old);
            var next = elements.remove(old.id());
            if (next == null) {
                edits.add(simple(Action.DELETE,key,null));
                continue;
            }
            if (!next.layer().equals(old.layer())) return "invalid_target";
            if (!old.anchors().equals(next.anchors())) {
                var moved = new Element(old.id(),old.layer(),old.scope(),next.anchors(),old.yaw(),old.pitch(),old.fields());
                edits.add(position(player,handle,room,old,moved));
            }
            if (!old.fields().equals(next.fields()))
                edits.add(simple(Action.EDIT,key,new Element(old.id(),old.layer(),old.scope(),next.anchors(),
                        old.yaw(),old.pitch(),next.fields())));
            if (old.yaw()!=next.yaw() || old.pitch()!=next.pitch()) edits.add(simple(Action.ROTATE,key,next));
            if (old.equals(next) && SCHEMA.layer(old.layer()).actions().contains(Action.REPAIR)) {
                var pos = old.anchors().get("pos");
                var chunk = player.serverLevel().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk != null && chunk.getBlockState(pos).isAir()) edits.add(simple(Action.REPAIR,key,null));
            }
        }
        for (Element added : elements.values()) edits.add(position(player,handle,room,null,added));
        var data = new DeploymentDelta(room,revision,view.fingerprint(),null,edits);
        return status(DeploymentAccess.save(player,handle,UUID.randomUUID(),data,receipt -> done.accept(status(receipt))));
    }

    private static Edit simple(Action action, Key key, Element value) {
        return new Edit(action,key,value,"",-1,Map.of(),Map.of());
    }

    private static Edit position(ServerPlayer player, DeploymentAccess.Handle handle, RoomId room,
                                 Element old, Element next) {
        var proofs = new LinkedHashMap<String,UUID>();
        var layer = SCHEMA.layer(next.layer());
        next.anchors().forEach((name,pos) -> {
            if (old != null && pos.equals(old.anchors().get(name))) return;
            // The editor supports manual integer coordinates. Require the native pick's placement rules,
            // standing space and a loaded player-visible destination, as well as the host's commit-time replay.
            var pick = layer.anchors().get(name);
            var proof = DeploymentAccess.toolPoint(player,handle,room,layer.id(),name,pos);
            if (pick == DeploymentDescriptor.Pick.STANDING &&
                    !DeploymentPicking.standing(player.serverLevel(),pos,null).isEmpty())
                throw new IllegalArgumentException("Unsafe spawn");
            if (pick == DeploymentDescriptor.Pick.ADJACENT && !player.serverLevel().getBlockState(pos).canBeReplaced())
                throw new IllegalArgumentException("Occupied anchor");
            proofs.put(name,proof.proof());
        });
        return new Edit(old == null ? Action.ADD : Action.MOVE,Key.of(layer,next),next,"",-1,Map.of(),proofs);
    }
}
