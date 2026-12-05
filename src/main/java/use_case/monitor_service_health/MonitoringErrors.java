package use_case.monitor_service_health;

/** Keeps operational error explanations useful when an exception has no message. */
final class MonitoringErrors {
    private MonitoringErrors() { }

    static String describe(RuntimeException exception) {
        String message = exception.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        String name = exception.getClass().getSimpleName();
        return name.isEmpty() ? exception.getClass().getName() : name;
    }
}
