import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Measures line coverage of the entity and use_case packages (issue #36) by running every check program
 * under the JaCoCo agent. Run from the project root with JDK 11 or later and Maven on the PATH:
 *
 *     java scripts/Coverage.java
 *
 * Maven fetches JaCoCo like any other dependency. Logs, execution data and the HTML report go to
 * target/coverage. The exit code is non-zero if a check fails or times out.
 */
public final class Coverage {
    private static final String JACOCO = "0.8.13";
    private static final String[] PACKAGES = {"entity", "use_case"};
    private static final long CHECK_TIMEOUT_SECONDS = 180;
    private static final Path OUT = Paths.get("target", "coverage");
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");

    public static void main(String[] args) throws Exception {
        if (!Files.isRegularFile(Paths.get("pom.xml"))) {
            throw new IllegalStateException("Run this from the project root: java scripts/Coverage.java");
        }
        Path tools = OUT.resolve("tools");
        Path logs = OUT.resolve("logs");
        Path classpathFile = Paths.get("target", "coverage-classpath.txt");
        Path exec = OUT.resolve("checks.exec");

        // A clean build, so classes deleted from the sources are not measured from stale class files.
        System.out.println("Building and fetching JaCoCo " + JACOCO + "...");
        maven("-q", "clean", "test-compile", "dependency:build-classpath", "-Dmdep.outputFile=" + classpathFile);
        maven("-q", "dependency:copy", "-Dartifact=org.jacoco:org.jacoco.agent:" + JACOCO + ":jar:runtime",
                "-DoutputDirectory=" + tools, "-Dmdep.stripVersion=true");
        maven("-q", "dependency:copy", "-Dartifact=org.jacoco:org.jacoco.cli:" + JACOCO + ":jar:nodeps",
                "-DoutputDirectory=" + tools, "-Dmdep.stripVersion=true");
        Files.createDirectories(logs);
        Path agent = tools.resolve("org.jacoco.agent-runtime.jar");
        Path cli = tools.resolve("org.jacoco.cli-nodeps.jar");

        String classpath = String.join(File.pathSeparator, Paths.get("target", "classes").toString(),
                Paths.get("target", "test-classes").toString(),
                new String(Files.readAllBytes(classpathFile), StandardCharsets.UTF_8).trim());
        String includes = Stream.of(PACKAGES).map(name -> name + ".*").collect(Collectors.joining(":"));
        List<String> failed = new ArrayList<>();
        List<String> checks = checkClasses();
        System.out.println("Running " + checks.size() + " check programs...");
        for (String check : checks) {
            Path log = logs.resolve(check + ".log");
            Process process = new ProcessBuilder(javaExecutable(),
                    "-javaagent:" + agent + "=destfile=" + exec + ",append=true,includes=" + includes,
                    "-Djava.awt.headless=true", "-cp", classpath, check)
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            boolean finished = process.waitFor(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly().waitFor();
            }
            if (!finished || process.exitValue() != 0) {
                failed.add(check);
                System.out.println("  FAILED " + check + (finished ? "" : " (timed out)") + ", see " + log);
            }
        }

        Path xml = OUT.resolve("report.xml");
        List<String> report = new ArrayList<>(List.of(javaExecutable(), "-jar", cli.toString(), "report",
                exec.toString(), "--sourcefiles", Paths.get("src", "main", "java").toString(),
                "--html", OUT.resolve("html").toString(), "--xml", xml.toString(), "--quiet"));
        for (String name : PACKAGES) {
            report.add("--classfiles");
            report.add(Paths.get("target", "classes", name).toString());
        }
        run(report);
        summarize(xml);
        System.out.println();
        System.out.println((checks.size() - failed.size()) + " of " + checks.size() + " check programs passed.");
        System.out.println("HTML report: " + OUT.resolve("html").resolve("index.html"));
        if (!failed.isEmpty()) {
            System.exit(1);
        }
    }

    /** Every test class with a main method, in a stable order. */
    private static List<String> checkClasses() throws IOException {
        Path root = Paths.get("src", "test", "java");
        try (Stream<Path> files = Files.walk(root)) {
            List<String> classes = new ArrayList<>();
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).sorted()
                    .collect(Collectors.toList())) {
                String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                if (source.contains("public static void main(String[] args)")) {
                    String relative = root.relativize(file).toString();
                    classes.add(relative.substring(0, relative.length() - ".java".length())
                            .replace(File.separatorChar, '.'));
                }
            }
            return classes;
        }
    }

    /** Prints line coverage per package and every uncovered line. */
    private static void summarize(Path xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        Document document = factory.newDocumentBuilder().parse(xml.toFile());
        System.out.println();
        System.out.printf("%-40s %s%n", "Package", "Lines covered");
        long covered = 0;
        long total = 0;
        List<String> missed = new ArrayList<>();
        NodeList packageNodes = document.getElementsByTagName("package");
        List<Element> packages = new ArrayList<>();
        for (int p = 0; p < packageNodes.getLength(); p++) {
            packages.add((Element) packageNodes.item(p));
        }
        packages.sort(Comparator.comparing(pkg -> pkg.getAttribute("name")));
        for (Element pkg : packages) {
            long[] lines = lineCounter(pkg);
            covered += lines[0];
            total += lines[0] + lines[1];
            System.out.printf("%-40s %d/%d%n", pkg.getAttribute("name").replace('/', '.'), lines[0],
                    lines[0] + lines[1]);
            NodeList sources = pkg.getElementsByTagName("sourcefile");
            for (int s = 0; s < sources.getLength(); s++) {
                Element source = (Element) sources.item(s);
                NodeList lineNodes = source.getElementsByTagName("line");
                for (int l = 0; l < lineNodes.getLength(); l++) {
                    Element line = (Element) lineNodes.item(l);
                    if (Integer.parseInt(line.getAttribute("ci")) == 0) {
                        missed.add(pkg.getAttribute("name") + "/" + source.getAttribute("name") + ":"
                                + line.getAttribute("nr"));
                    }
                }
            }
        }
        System.out.printf("%-40s %d/%d (%.1f%%)%n", "Total", covered, total, total == 0 ? 100.0 : 100.0 * covered / total);
        System.out.println();
        System.out.println(missed.isEmpty() ? "No uncovered lines." : "Uncovered lines:");
        missed.forEach(line -> System.out.println("  " + line));
    }

    /** The LINE counter that belongs directly to the element: {covered, missed}. */
    private static long[] lineCounter(Element element) {
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element && ((Element) child).getTagName().equals("counter")
                    && ((Element) child).getAttribute("type").equals("LINE")) {
                Element counter = (Element) child;
                return new long[]{Long.parseLong(counter.getAttribute("covered")),
                        Long.parseLong(counter.getAttribute("missed"))};
            }
        }
        return new long[]{0, 0};
    }

    private static void maven(String... arguments) throws Exception {
        List<String> command = new ArrayList<>();
        command.add(WINDOWS ? "mvn.cmd" : "mvn");
        command.addAll(List.of(arguments));
        run(command);
    }

    private static void run(List<String> command) throws Exception {
        int exit = new ProcessBuilder(command).inheritIO().start().waitFor();
        if (exit != 0) {
            throw new IllegalStateException("Command failed (" + exit + "): " + String.join(" ", command));
        }
    }

    private static String javaExecutable() {
        return Paths.get(System.getProperty("java.home"), "bin", WINDOWS ? "java.exe" : "java").toString();
    }
}
