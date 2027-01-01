package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.deployment.DeploymentBatch;
import com.cdp.codpattern.app.match.deployment.DeploymentResult;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.network.map.DeploymentDeltaWire;
import com.cdp.codpattern.network.map.DeploymentReceipt;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

import java.util.*;

import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesNativeEdits.*;

/** The host owns the UI timeline. Verify all data the addon supplies for replay and conflict handling. */
public final class ZombiesDeployDraftSessionCompatTest {
    private ZombiesDeployDraftSessionCompatTest() {}

    public static void main(String[] args) {
        closeWaitsForTheMatchingSuccessfulResponse();
        var p = element("weaponWalls","left",BlockPos.ZERO);
        var q = element("sodaMachines","right",BlockPos.ZERO.east(4));
        var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,p),edit(ADD,q));
        var base = view(doc);
        var rotated = change(p,"facing","east");
        var copy = element("weaponWalls","right2",BlockPos.ZERO.east(8));
        var pending = List.of(edit(EDIT,rotated),edit(ADD,copy),edit(DELETE,q));
        DeploymentDelta delta = new DeploymentDelta(base.room(),base.revision(),base.fingerprint(),null,pending);
        byte[] bytes = DeploymentDeltaWire.encode(delta);
        require(DeploymentDeltaWire.decode(bytes).equals(delta),"lossless staged actions");
        var candidate = apply(base,pending);
        require(candidate.elements().equals(List.of(rotated,copy)) && base.elements().equals(List.of(p,q)),
                "staged objects remain selectable, deleted objects disappear and discard retains baseline");
        var saved = prepare(doc,candidate).persisted();
        require(get(saved,p.layer(),0).equals(rotated) && get(saved,p.layer(),1).equals(copy),"published fields");
        var inverse = update(saved,edit(DELETE,copy),edit(EDIT,p),edit(ADD,q));
        require(view(inverse).equals(base),"mixed inverse edits restore original selection and values");
        require(prepare(inverse,apply(view(inverse),pending)).persisted().equals(saved),"replay reproduces publication");
        require(update(doc,edit(EDIT,p)).equals(doc),"unchanged field acknowledgment has no effect");
        var branch = change(p,"facing","west");
        var branched = update(inverse,edit(EDIT,branch));
        require(get(branched,p.layer(),0).equals(branch) && !branched.equals(saved),"new branch");
        var current = new DeploymentView(base.room(),"new-revision",base.fingerprint(),base.dimension(),
                base.first(),base.second(),"",base.elements());
        try {
            DeploymentBatch.apply(SCHEMA,current,delta,(layer,previous,edit) -> {});
            throw new AssertionError("stale delta replay");
        } catch (DeploymentBatch.Rejected stale) {
            require(stale.problem().code().equals("stale"),"stale baseline");
        }
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var receipt = new DeploymentReceipt(UUID.randomUUID(),UUID.randomUUID(),new DeploymentResult(base.room(),"v2",""));
            receipt.encode(buf);
            require(DeploymentReceipt.decode(buf).equals(receipt),"response action and revision");
        } finally { buf.release(); }
        System.out.println("PASS detached staged state, branch, inverse, replay and session response correlation");
    }

    public static void closeWaitsForTheMatchingSuccessfulResponse() {
        UUID session = UUID.randomUUID(), operation = UUID.randomUUID();
        var room = RoomId.of("zombies","draft");
        var success = new DeploymentResult(room,"next","");
        var receipt = new DeploymentReceipt(session,operation,success);
        require(receipt.operation().equals(operation) && receipt.session().equals(session)
                && receipt.result().success(),"matching success");
        require(!receipt.equals(new DeploymentReceipt(UUID.randomUUID(),operation,success))
                && !receipt.equals(new DeploymentReceipt(session,UUID.randomUUID(),success)),"late and foreign responses");
        for (String code : List.of("queued","validation","stale","save_failed_rolled_back","empty","denied"))
            require(!new DeploymentReceipt(session,operation,DeploymentResult.fail(code)).result().success(),code);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
