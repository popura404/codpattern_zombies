package com.cdp.codpattern.architecture;

import com.cdp.codpattern.app.match.model.ModePlayerValue;
import com.cdp.codpattern.app.match.model.result.ModeErrorCode;
import com.cdp.codpattern.app.match.model.result.ModeOperationResult;
import com.cdp.codpattern.app.match.deployment.api.DeploymentProblem;
import com.cdp.codpattern.network.map.DeploymentDeltaWire;
import com.cdp.codpattern.app.zombies.service.ZombiesErrorCode;
import com.cdp.codpattern.app.zombies.service.ZombiesServiceResult;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ModeOperationResultCompatTest {
    private ModeOperationResultCompatTest() {
    }

    public static void main(String[] args) {
        errorCodesAreValueBased();
        serviceResultRoundTripPreservesNamedDataAndDiagnostics();
        deployResultRoundTripPreservesIndependentMessagesAndOrderedArguments();
        incompatibleFacadeConversionsFailInsteadOfDroppingData();
        System.out.println("PASS mode operation result compat");
    }

    private static void errorCodesAreValueBased() {
        require(ModeErrorCode.of(" object.busy ").equals(ModeErrorCode.of("object.busy")),
                "normalized keys should compare by value");
        require(ModeErrorCode.of("") == ModeErrorCode.OK, "blank keys should use the OK singleton");
        require(ZombiesErrorCode.of("object.busy").toModeErrorCode().equals(ModeErrorCode.of("object.busy")),
                "Zombies error codes should preserve their stable key");
    }

    private static void serviceResultRoundTripPreservesNamedDataAndDiagnostics() {
        Map<String, ModePlayerValue> parameters = new LinkedHashMap<>();
        parameters.put("cost", ModePlayerValue.ofInt(750));
        parameters.put("objectId", ModePlayerValue.ofString("wall-1"));
        ZombiesServiceResult<String> source = new ZombiesServiceResult<>(
                false,
                ZombiesErrorCode.OBJECT_BUSY,
                parameters,
                Optional.of("retained-value"),
                "diagnostic only");

        ModeOperationResult<String> neutral = source.toModeResult();
        require(neutral.messageKey().isEmpty(), "service result must not invent a message key");
        require(neutral.arguments().isEmpty(), "service result must not invent ordered arguments");
        require(source.equals(ZombiesServiceResult.fromModeResult(neutral)),
                "service result should survive a lossless neutral round trip");
    }

    private static void deployResultRoundTripPreservesIndependentMessagesAndOrderedArguments() {
        var first = new DeploymentProblem("invalid_target", "deployment.codpattern_zombies.zombies.error.invalid",
                List.of("alpha", "beta"), DeploymentProblem.Severity.ERROR, "wall-1", "facing");
        var second = new DeploymentProblem("invalid_target", "deployment.codpattern_zombies.zombies.error.occupied",
                List.of("alpha", "beta"), DeploymentProblem.Severity.NOT_READY, "barrier-1", "areaFrom");
        require(first.code().equals(second.code()), "one error code can carry different presentation keys");
        require(!first.translationKey().equals(second.translationKey()), "translation keys are independent of error codes");
        require(first.args().equals(List.of("alpha", "beta")), "preserve ordered translation arguments");
        var both = List.of(first, second);
        require(both.equals(DeploymentDeltaWire.problems(DeploymentDeltaWire.problems(both))),
                "deployment problems must round-trip without dropping severity, field or arguments");
    }

    private static void incompatibleFacadeConversionsFailInsteadOfDroppingData() {
        ModeOperationResult<Void> deployOnly = new ModeOperationResult<>(
                false,
                ModeErrorCode.of("failure"),
                "message.fixture",
                Map.of(),
                List.of("arg"),
                Optional.empty(),
                "");
        requireThrows(() -> ZombiesServiceResult.fromModeResult(deployOnly),
                "service facade should reject presentation fields it cannot represent");

        ModeOperationResult<Void> serviceOnly = new ModeOperationResult<>(
                false,
                ModeErrorCode.of("failure"),
                "message.fixture",
                Map.of("cost", ModePlayerValue.ofInt(1)),
                List.of(),
                Optional.empty(),
                "diagnostic");
        requireThrows(() -> ZombiesServiceResult.fromModeResult(serviceOnly),
                "service facade should reject a mixed presentation and diagnostic result");
    }

    private static void requireThrows(Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
