package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.deployment.api.DeploymentProblem;
import com.cdp.codpattern.app.match.deployment.api.DeploymentValidator.Issue;
import com.cdp.codpattern.network.map.DeploymentDeltaWire;

import java.util.*;

public final class ZombiesDeployIssueRoutingCompatTest {
    private ZombiesDeployIssueRoutingCompatTest() {}

    public static void main(String[] args) {
        var arguments = new ArrayList<>(List.of("x=3, y=8, z=5"));
        var target = new Issue("invalid_target","deployment.codpattern_zombies.zombies.error.occupied",
                arguments,"station-15","interactionPos");
        var problem = DeploymentProblem.from(target,DeploymentProblem.Severity.ERROR);
        var fallback = new DeploymentProblem("invalid_target","deployment.codpattern_zombies.zombies.error.invalid",
                List.of("map.missing_endtp"),DeploymentProblem.Severity.NOT_READY,"","");
        arguments.clear();
        if (problem.args().size() != 1) throw new AssertionError("immutable arguments");
        var expected = List.of(problem,fallback);
        var encoded = DeploymentDeltaWire.problems(expected);
        var actual = DeploymentDeltaWire.problems(encoded);
        if (!actual.equals(expected) || !Arrays.equals(DeploymentDeltaWire.problems(actual),encoded))
            throw new AssertionError("target and map fallback must round trip with severity");
        var many = DeploymentDeltaWire.problems(DeploymentDeltaWire.problems(Collections.nCopies(65,problem)));
        if (many.size() != 64 || !many.get(63).equals(problem)) throw new AssertionError("bounded diagnostics");
        try {
            DeploymentDeltaWire.problems(Arrays.copyOf(encoded,encoded.length+1));
            throw new AssertionError("trailing problem bytes");
        } catch (IllegalArgumentException expectedFailure) {
            // malformed packets never supply a target
        }
        System.out.println("PASS V2 issue IDs, field, arguments, severity, map fallback and limits");
    }
}
