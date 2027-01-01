package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.DeploymentBatch;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.google.gson.JsonObject;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;

import java.util.*;

/** Detached native-codec tests. These never write files or touch a world. Packet tests use ZombiesWorkbench. */
public final class ZombiesNativeEdits {
    public static final DeploymentDescriptor SCHEMA = ZombiesDeploymentModule.providers().get(0).descriptor();
    public static final BlockPos A = new BlockPos(-32,-2,-32);
    public static final BlockPos B = new BlockPos(64,256,64);
    private static final RoomId ROOM = RoomId.of("zombies","edit-fixture");
    private static final String DIMENSION = "minecraft:overworld";
    private static final String REVISION = "test-revision";

    private ZombiesNativeEdits() {}

    public static JsonObject encode(ZombiesMapObjects objects) {
        return MapDefinitionCodec.encode(MapData.CODEC,
                new MapData(1,"zombies",ROOM.mapName(),DIMENSION,new AreaData(A,B),Optional.empty(),objects));
    }

    public static ZombiesMapObjects decode(JsonObject document) {
        return MapDefinitionCodec.decode(MapData.CODEC,document).objects();
    }

    public static DeploymentView view(JsonObject document) {
        var canonical = MapDefinitionCodec.encode(MapData.CODEC,MapDefinitionCodec.decode(MapData.CODEC,document));
        return new DeploymentView(ROOM,REVISION,SCHEMA.fingerprint(),DIMENSION,A,B,"",
                ZombiesEdit.read(canonical,REVISION));
    }

    public static Element get(JsonObject document, String layer, int index) {
        return view(document).elements().stream().filter(e -> e.layer().equals(layer)).skip(index).findFirst().orElseThrow();
    }

    public static Element element(String type, String id, BlockPos pos) {
        var schema = SCHEMA.layer(type);
        var anchors = new LinkedHashMap<String,BlockPos>();
        var fields = new LinkedHashMap<String,List<String>>();
        schema.anchors().keySet().forEach(anchor -> anchors.put(anchor,pos));
        for (var field : schema.fields()) if (!field.initial().isEmpty()) fields.put(field.id(),List.of(field.initial()));
        return new Element(id,type,"global",anchors,0,0,fields);
    }

    public static Element change(Element source, String field, String... values) {
        var fields = new LinkedHashMap<>(source.fields());
        if (values.length == 0) fields.remove(field); else fields.put(field,List.of(values));
        return new Element(source.id(),source.layer(),source.scope(),source.anchors(),source.yaw(),source.pitch(),fields);
    }

    public static Edit edit(Action action, Element e) {
        var layer = SCHEMA.layer(e.layer());
        return action == Action.DELETE || action == Action.REPAIR
                ? new Edit(action,DeploymentDelta.Key.of(layer,e),null,"",-1,Map.of(),Map.of())
                : Edit.put(action,layer,e,Map.of());
    }

    public static Edit clear(String layer, int count) {
        var key = new DeploymentDelta.Key(SCHEMA.layer(layer).section(),layer,"global","");
        return new Edit(Action.CLEAR,key,null,"",count,Map.of(),Map.of());
    }

    public static Element move(Element item, String key, BlockPos position) {
        var anchors = new LinkedHashMap<>(item.anchors());
        anchors.put(key,position);
        return new Element(item.id(),item.layer(),item.scope(),anchors,item.yaw(),item.pitch(),item.fields());
    }

    public static DeploymentWriter.Candidate apply(DeploymentView view, List<Edit> edits) {
        var delta = new DeploymentDelta(view.room(),view.revision(),view.fingerprint(),null,edits);
        return DeploymentBatch.apply(SCHEMA,view,delta,(layer,old,edit) -> {});
    }

    public static DeploymentWriter.Prepared prepare(JsonObject document, DeploymentWriter.Candidate candidate) {
        var base = new DeploymentWriter.Base(ROOM,REVISION,DIMENSION,document,
                MapDefinitionCodec.encode(MapData.CODEC,MapDefinitionCodec.decode(MapData.CODEC,document)),
                view(document).elements());
        return ZombiesDeployment.INSTANCE.writer().orElseThrow().prepare(base,candidate);
    }

    public static JsonObject update(JsonObject document, Edit... edits) {
        return prepare(document,apply(view(document),List.of(edits))).persisted();
    }

    public static List<DeploymentValidator.Issue> issues(JsonObject document, DeploymentValidator.Purpose purpose) {
        var candidate = apply(view(document),List.of());
        return ZombiesDeployment.INSTANCE.validator().orElseThrow().validate(prepare(document,candidate),candidate,purpose);
    }

    public static void rejects(JsonObject document, Edit edit) {
        String original = document.toString();
        try {
            update(document,edit);
            throw new AssertionError("Accepted " + edit);
        } catch (IllegalArgumentException rejected) {
            if (!document.toString().equals(original)) throw new AssertionError("Mutated input on rejection");
        }
    }
}
