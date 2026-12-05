package view;

import interface_adapter.investigate_incident.IncidentDetailsState;
import interface_adapter.investigate_incident.IncidentListItem;
import interface_adapter.investigate_incident.IncidentViewModel;
import interface_adapter.investigate_incident.InvestigateIncidentController;
import interface_adapter.recover_service.RecoveryController;
import interface_adapter.recover_service.RecoveryViewModel;
import use_case.investigate_incident.FailureInput;
import use_case.investigate_incident.FailureProcessingResult;
import use_case.investigate_incident.IncidentInputBoundary;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import static support.Checks.check;

/** Headless checks of incident selection, evidence visibility and recovery action placement. */
public final class IncidentUiChecks {
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(IncidentUiChecks::rendersOnlyTheSelectedIncident);
        System.out.println("UC3 Swing view checks passed");
    }

    private static void rendersOnlyTheSelectedIncident() {
        IncidentViewModel model = new IncidentViewModel();
        RecoveryViewModel recovery = new RecoveryViewModel();
        IncidentView view = new IncidentView(model, new RecoveryController(null, recovery, SwingUtilities::invokeLater),
                recovery);
        Selection requests = new Selection();
        view.connect(new InvestigateIncidentController(requests));
        JButton refresh = find(view, JButton.class, button -> button.getText().equals("Refresh"));
        JButton shortcut = find(view, JButton.class, button -> button.getText().equals("Go to recovery"));
        JLabel evidenceHeading = find(view, JLabel.class, label -> label.getText().equals("Evidence"));
        JButton progress = find(view, JButton.class, button -> button.getText().equals("Check recovery progress"));
        check(!refresh.isEnabled() && !shortcut.isEnabled()
                        && !visibleIn(view, evidenceHeading) && !visibleIn(view, progress),
                "An empty roster hides incident details and disables Refresh");

        UUID system = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        view.showSystems(Map.of(system, "Orders"));
        check(refresh.isEnabled() && system.equals(requests.systemId), "A saved system enables listing and refresh");
        model.setIncidents(List.of(new IncidentListItem(first, "Investigating", "Investigating — Orders"),
                new IncidentListItem(second, "Investigating", "Investigating — Billing")));
        JList<?> incidents = find(view, JList.class, list -> list.getModel().getSize() == 2);
        incidents.setSelectedIndex(1);
        check(second.equals(requests.incidentId), "Opening the second row uses its incident ID");

        model.setDetails(details(first, "Stale details"));
        check(!visibleIn(view, evidenceHeading) && !visibleIn(view, progress),
                "Details for a different row leave the selected incident's cards hidden");
        model.setDetails(details(second, "The check returned HTTP 503."));
        JTextArea evidence = find(view, JTextArea.class, area -> area.getText().equals("The check returned HTTP 503."));
        check(visibleIn(view, evidenceHeading) && visibleIn(view, evidence)
                        && evidence.getLineWrap() && !evidence.isEditable(),
                "The selected incident displays its evidence as wrapping, read-only text");
        check(visibleIn(view, progress) && progress.isEnabled() && shortcut.isEnabled(),
                "Recovery is available alongside the selected unresolved incident");

        requests.incidentId = null;
        refresh.doClick(0);
        check(system.equals(requests.systemId) && second.equals(requests.incidentId),
                "Refresh reloads the list and the selected incident");
        incidents.setSelectedIndex(0);
        check(first.equals(requests.incidentId) && !shortcut.isEnabled() && !visibleIn(view, progress),
                "Switching rows hides the previous recovery card until the new incident loads");
        model.setDetails(details(second, "A late response from the previous incident."));
        check(!shortcut.isEnabled(), "A late response cannot enable the shortcut for the wrong incident");
        model.setDetails(details(first, "Current incident evidence."));
        check(shortcut.isEnabled() && visibleIn(view, progress),
                "The shortcut becomes available when the requested incident is displayed");
        model.setIncidents(List.of());
        check(!shortcut.isEnabled() && !visibleIn(view, evidenceHeading) && !visibleIn(view, progress),
                "A removed incident clears the evidence and recovery controls");
    }

    private static IncidentDetailsState details(UUID id, String evidence) {
        return IncidentDetailsState.builder(id)
                .title("Incident details")
                .status("Investigating")
                .suspectedCause("Suspected cause")
                .evidence(evidence)
                .recommendationNote("Manual recovery available.")
                .build();
    }

    private static boolean visibleIn(Container root, Component component) {
        for (Component current = component; current != null; current = current.getParent()) {
            if (!current.isVisible()) {
                return false;
            }
            if (current == root) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Component> T find(Container parent, Class<T> type, Predicate<T> matches) {
        for (Component child : parent.getComponents()) {
            if (type.isInstance(child) && matches.test(type.cast(child))) {
                return type.cast(child);
            }
            if (child instanceof Container) {
                T nested = find((Container) child, type, matches);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static final class Selection implements IncidentInputBoundary {
        private UUID systemId;
        private UUID incidentId;

        @Override
        public void listIncidents(UUID id) {
            systemId = id;
        }

        @Override
        public void openIncident(UUID id) {
            incidentId = id;
        }

        @Override
        public FailureProcessingResult processFailure(FailureInput input) {
            throw new AssertionError("Viewing incidents should not process a failure");
        }
    }
}
