package data_access.docker;

import com.github.dockerjava.transport.DockerHttpClient;
import use_case.recover_service.ContainerOperationException;
import use_case.recover_service.ContainerOperator;
import use_case.recover_service.ContainerState;
import use_case.recover_service.ContainerStateReader;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;

import static data_access.docker.DockerEngineInspector.containerPath;
import static data_access.docker.DockerEngineInspector.requirePermission;
import static use_case.recover_service.ContainerOperationException.Kind.FAILED;
import static use_case.recover_service.ContainerOperationException.Kind.PERMISSION_DENIED;
import static use_case.recover_service.ContainerOperationException.Kind.UNAVAILABLE;
import static use_case.recover_service.ContainerOperationException.Kind.UNKNOWN_OUTCOME;

/** Adapts PR #13's Engine client to the recovery ports. */
public final class DockerRecoveryGateway implements ContainerStateReader, ContainerOperator {
    private static final String START = "start";

    private final DockerInspector inspector;
    private final DockerEngineInspector.TransportFactory transports;
    private final Duration timeout;

    public DockerRecoveryGateway(DockerEngineInspector inspector, Duration timeout) {
        this(inspector, DockerEngineInspector::defaultTransport, timeout);
    }

    DockerRecoveryGateway(DockerInspector inspector, DockerEngineInspector.TransportFactory transports,
                          Duration timeout) {
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.transports = Objects.requireNonNull(transports, "transports");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Docker recovery timeout must be positive");
        }
    }

    @Override
    public ContainerState inspect(String containerId) {
        try {
            DockerInspection result = inspector.inspect(containerId, timeout);
            return new ContainerState(ContainerState.Status.valueOf(result.getState().name()),
                    result.isOomKilled(), result.getContainerId().orElse(null));
        } catch (DockerEngineInspector.DockerPermissionException exception) {
            throw new ContainerOperationException(PERMISSION_DENIED, exception.getMessage(), exception);
        } catch (IOException exception) {
            throw new ContainerOperationException(UNAVAILABLE, exception.getMessage(), exception);
        }
    }

    @Override
    public void start(String containerId) {
        operate(containerId, START);
    }

    @Override
    public void unpause(String containerId) {
        operate(containerId, "unpause");
    }

    @Override
    public void restart(String containerId) {
        operate(containerId, "restart");
    }

    private void operate(String containerId, String operation) {
        DockerHttpClient.Request.Builder request = DockerHttpClient.Request.builder()
                .method(DockerHttpClient.Request.Method.POST)
                .path(containerPath(containerId, operation));
        boolean starting = START.equals(operation);
        if (!starting) {
            // A streamed entity prevents Apache HttpClient from replaying RESTART or UNPAUSE.
            request.body(InputStream.nullInputStream());
        }
        DockerHttpClient transport;
        try {
            transport = transports.open(timeout);
        } catch (IOException | RuntimeException exception) {
            throw new ContainerOperationException(UNAVAILABLE, "Could not open Docker transport: " + exception.getMessage(), exception);
        }
        // Docker rejects a streamed START. A repeated START on a running container returns 304.
        try (DockerHttpClient client = transport;
             DockerHttpClient.Response response = client.execute(request.build())) {
            int status = response.getStatusCode();
            requirePermission(status);
            if (status == 204 || (starting && status == 304)) {
                return;
            }
            String detail = status == 404 ? "Container was not found" : "Docker Engine rejected " + operation;
            throw new ContainerOperationException(FAILED, detail + " (HTTP " + status + ")");
        } catch (DockerEngineInspector.DockerPermissionException exception) {
            throw new ContainerOperationException(PERMISSION_DENIED, exception.getMessage(), exception);
        } catch (ContainerOperationException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new ContainerOperationException(UNKNOWN_OUTCOME,
                    "The result is uncertain because Docker did not complete the request: " + exception.getMessage(),
                    exception);
        }
    }
}
