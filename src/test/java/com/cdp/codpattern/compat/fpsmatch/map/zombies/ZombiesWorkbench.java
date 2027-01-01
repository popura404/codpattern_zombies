package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.ModeModules;
import com.cdp.codpattern.app.match.deployment.*;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Access;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.network.map.DeploymentCommands;
import com.cdp.codpattern.network.map.DeploymentDeltaWire;
import com.mojang.authlib.GameProfile;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.util.*;
import java.util.function.BooleanSupplier;

/** One online GameTest actor. Every edit goes through OPEN, catalog, framed payloads and the host queue.
 * The caller must stay under the eight requests per twenty ticks window, including OPEN and catalog. */
public final class ZombiesWorkbench implements AutoCloseable {
    public final ServerPlayer player;
    public final DeploymentClientGameTests client;
    public final ServerLevel level;
    private final GameTestHelper helper;
    private final Map<BlockPos,BlockState> terrain = new LinkedHashMap<>();

    public ZombiesWorkbench(GameTestHelper helper, ToolSource source) {
        this(helper, source, () -> true);
    }

    public ZombiesWorkbench(GameTestHelper helper, ToolSource source, BooleanSupplier operator) {
        this.helper = helper;
        level = helper.getLevel();
        player = actor(helper, operator);
        client = new DeploymentClientGameTests(player,source);
        var capability = client.negotiate().get("zombies");
        helper.assertTrue(capability != null && capability.access().equals(EnumSet.allOf(Access.class)),
                "Missing unified rights for " + source + " " + capability);
    }

    public static ServerPlayer actor(GameTestHelper helper, BooleanSupplier operator) {
        return actor(helper,operator,new ArrayList<>());
    }

    public static ServerPlayer actor(GameTestHelper helper, BooleanSupplier operator, List<String> messages) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        var player = new ServerPlayer(level.getServer(),level,new GameProfile(id,"z-" + id.toString().substring(0,8))) {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component message) {
                messages.add(message.toString());
                super.sendSystemMessage(message);
            }
            @Override public boolean hasPermissions(int n) { return operator.getAsBoolean() && n <= 2; }
            @Override public net.minecraft.commands.CommandSourceStack createCommandSourceStack() {
                return super.createCommandSourceStack().withPermission(operator.getAsBoolean() ? 2 : 0);
            }
        };
        ZombiesTestPlayers.connect(player);
        var p = helper.absolutePos(new BlockPos(1,3,1));
        player.moveTo(p.getX()+.5,p.getY(),p.getZ()+.5,0,0);
        level.addNewPlayer(player);
        try { ZombiesTestPlayers.online(player,true); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        return player;
    }

    public static void leave(ServerPlayer player) {
        DeploymentSessionService.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
        try { ZombiesTestPlayers.online(player,false); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        player.serverLevel().removePlayerImmediately(player,Entity.RemovalReason.DISCARDED);
    }

    public static DeploymentProvider provider() {
        return ModeModules.catalog().deploymentProvider("zombies").orElseThrow();
    }

    public static ZombiesMap map(RoomId room) {
        return (ZombiesMap) FPSMCore.getInstance().getMapByTypeWithName("zombies",room.mapName()).orElseThrow();
    }

    /**
     * Only the 1x1 template is cleared by GameTest. Prepare explicit fixture cells before taking
     * any hits or injecting conflicts so naturally generated stone, vines and water cannot decide
     * whether a test passes. Do not use this for existing map elements or REPAIR targets.
     */
    public void prepareEmpty(BlockPos feet) {
        prepareEmpty(level,terrain,feet,Blocks.STONE.defaultBlockState());
    }

    public static void prepareEmpty(ServerLevel level, Map<BlockPos,BlockState> terrain, BlockPos feet, BlockState support) {
        for (var pos : List.of(feet,feet.above(),feet.below(),feet.east(),feet.west(),feet.north(),feet.south())) {
            var state = level.getBlockState(pos);
            if (state.hasBlockEntity()) throw new AssertionError("fixture overlaps a block entity "+pos);
            terrain.putIfAbsent(pos,state);
            level.setBlock(pos,pos.equals(feet.below()) ? support : Blocks.AIR.defaultBlockState(),2);
        }
    }

    /** Fixtures place a support block before tracing. The packet carries a real visible top-face hit. */
    public DeploymentPicking.Hit hit(BlockPos target) {
        var support = target.below();
        if (level.getBlockState(support).isAir()) {
            terrain.putIfAbsent(support,level.getBlockState(support));
            level.setBlockAndUpdate(support,Blocks.STONE.defaultBlockState());
        }
        var hit = DeploymentPicking.trace(level,target.getCenter(),new Vec3(0,-1,0));
        helper.assertTrue(hit.valid() && hit.face() == Direction.UP && hit.block().equals(support),
                "Fixture top face " + target + " " + hit);
        var error = DeploymentPicking.verify(player,hit,false);
        helper.assertTrue(error.isEmpty(),"fixture hit cannot be confirmed " + target + " " + hit + " " + error);
        return hit;
    }

    public DeploymentCreation request(String name, BlockPos first, BlockPos second) {
        prepareEmpty(first.above());
        prepareEmpty(second.above());
        return new DeploymentCreation("zombies",name,hit(first.above()),hit(second.above()),null,null);
    }

    public RoomId create(String name, BlockPos first, BlockPos second) {
        var result = send("create",UUID.randomUUID(),DeploymentCommands.create(request(name,first,second)));
        var room = RoomId.of("zombies",name);
        helper.assertTrue(result.success() && room.equals(result.room()),"Zombies creation " + result);
        return room;
    }

    public DeploymentResult send(String action, UUID operation, byte[] packet) {
        long sequence = client.submit(action,operation,packet);
        var queued = client.receipt(operation,sequence);
        if (!queued.error().equals("queued")) return queued;
        client.flush();
        return client.receipt(operation,sequence);
    }

    public static Element element(String layer, String id, BlockPos pos) {
        var schema = provider().descriptor().layer(layer);
        var fields = new LinkedHashMap<String,List<String>>();
        var anchors = new LinkedHashMap<String,BlockPos>();
        for (var field : schema.fields()) if (!field.initial().isEmpty()) fields.put(field.id(),List.of(field.initial()));
        for (var anchor : schema.anchors().keySet()) anchors.put(anchor,pos);
        return new Element(id,layer,"global",anchors,0,0,fields);
    }

    public static Element change(Element e, String key, String... values) {
        var fields = new LinkedHashMap<>(e.fields());
        if (values.length == 0) fields.remove(key); else fields.put(key,List.of(values));
        return new Element(e.id(),e.layer(),e.scope(),e.anchors(),e.yaw(),e.pitch(),fields);
    }

    public Edit place(Element next) { return place(null,next); }

    public Edit place(Element previous, Element next) {
        var hits = new LinkedHashMap<String,DeploymentPicking.Hit>();
        next.anchors().forEach((key,pos) -> {
            if (previous == null || !pos.equals(previous.anchors().get(key))) hits.put(key,hit(pos));
        });
        return Edit.put(previous == null ? Action.ADD : Action.MOVE,
                provider().descriptor().layer(next.layer()),next,hits);
    }

    public static Element anchored(Element item, String key, BlockPos pos) {
        var anchors = new LinkedHashMap<>(item.anchors());
        anchors.put(key,pos);
        return new Element(item.id(),item.layer(),item.scope(),anchors,item.yaw(),item.pitch(),item.fields());
    }

    public static java.nio.file.Path file(ServerLevel level, RoomId room) {
        return com.cdp.codpattern.config.storage.ServerMapStorage.get(level.getServer()).paths()
                .map(room.gameType(),room.mapName()).resolve("map.json");
    }

    /** Exercise the real mutation provider's disk decode and native map constructor without reloading unrelated tests. */
    public static com.cdp.codpattern.app.zombies.map.ZombiesMapObjects reload(ServerLevel level, RoomId room) throws Exception {
        var data = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file(level,room))).getAsJsonObject();
        var registry = (com.cdp.codpattern.app.match.persistence.ModeMapMutationProvider)
                com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.persistenceProvider();
        var copy = (ZombiesMap)registry.createRenamed(level,data,"disk-" + UUID.randomUUID().toString().substring(0,8));
        try {
            if (copy == map(room)) throw new AssertionError("expected a new map");
            return copy.objects();
        } finally { registry.retire(copy); }
    }

    public static Edit edit(Action action, Element element) {
        var layer = provider().descriptor().layer(element.layer());
        return switch (action) {
            case DELETE, REPAIR -> new Edit(action,DeploymentDelta.Key.of(layer,element),null,"",-1,Map.of(),Map.of());
            case ROTATE, EDIT -> Edit.put(action,layer,element,Map.of());
            default -> throw new IllegalArgumentException("Action requires placement or count evidence " + action);
        };
    }

    public static Edit clear(String layer, int count) {
        var schema = provider().descriptor().layer(layer);
        return new Edit(Action.CLEAR,new DeploymentDelta.Key(schema.section(),layer,"global",""),
                null,"",count,Map.of(),Map.of());
    }

    public static DeploymentDelta delta(DeploymentView view, List<Edit> edits) {
        return new DeploymentDelta(view.room(),view.revision(),view.fingerprint(),null,edits);
    }

    public DeploymentResult submit(DeploymentDelta delta) {
        return send("save",UUID.randomUUID(),DeploymentDeltaWire.encode(delta));
    }

    public DeploymentView save(DeploymentView before, List<Edit> edits) {
        var op = UUID.randomUUID();
        var result = send("save",op,DeploymentDeltaWire.encode(delta(before,edits)));
        if (!result.success()) throw new AssertionError("Save " + result + " " + client.problems(op));
        var after = client.read(before.room());
        helper.assertTrue(after.revision().equals(result.revision()), "Receipt revision differs from readback");
        return after;
    }

    @Override public void close() {
        try { client.close(); }
        finally {
            leave(player);
            terrain.forEach((position,state) -> {
                if (level.getBlockState(position).is(Blocks.STONE) || level.isEmptyBlock(position)) level.setBlock(position,state,2);
            });
        }
    }
}
