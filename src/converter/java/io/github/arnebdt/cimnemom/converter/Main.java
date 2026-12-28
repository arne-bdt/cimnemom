package io.github.arnebdt.cimnemom.converter;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** The command line of the converter. */
// [impl->dsn~conversion-command~1]
public final class Main {
    static final int COMPLETE = 0;
    static final int FAILED = 1;
    static final int WRONG_ARGUMENTS = 2;
    static final int INCOMPLETE = 3;
    private static final String RECORD = "conversion-record.json";
    private static final String REPORT = "conversion-report.txt";
    private static final String USAGE = """
            Converts models between CGMES 2.4.15 and 3.0.

              convert --to VERSION --output DIRECTORY [--nodes] [--record FILE].. FILE..
                            convert the files of a delivery together (EQ, SSH, TP and boundary)
              report FILE   print a conversion record as text
              help          print this text

            FILE is a CIMXML file, a ZIP file or a directory. VERSION is 2.4.15 or 3.0.
            --output  a directory that is new or empty. It also gets the files
                      conversion-record.json and conversion-report.txt
            --nodes   add connectivity nodes, for files in version 3.0 that go to others
            --record  the record of the conversion in the other direction. It gives the original
                      identifiers and values

            Exit codes: 0 all files are converted. 1 an error, and no output. 2 wrong arguments.
            3 the output is complete, but some files have a profile without rules, for example SV.
            """;

    private Main() {
    }

    /** The arguments are not correct. */
    private static final class ArgumentException extends Exception {
        private static final long serialVersionUID = 1L;

        ArgumentException(String message) {
            super(message);
        }
    }

    public static void main(String[] arguments) {
        System.exit(run(List.of(arguments), new PrintStream(System.out, true, StandardCharsets.UTF_8),
                new PrintStream(System.err, true, StandardCharsets.UTF_8)));
    }

    static int run(List<String> arguments, PrintStream out, PrintStream err) {
        try {
            var command = arguments.isEmpty() ? "help" : arguments.getFirst();
            var rest = arguments.subList(Math.min(1, arguments.size()), arguments.size());
            return switch (command) {
                case "convert" -> convert(rest, out);
                case "report" -> report(rest, out);
                case "help", "--help", "-h" -> {
                    out.print(USAGE);
                    yield COMPLETE;
                }
                default -> throw new ArgumentException("unknown command " + command);
            };
        } catch (ArgumentException | InvalidPathException e) {
            err.println(e.getMessage() + "\n\n" + USAGE);
            return WRONG_ARGUMENTS;
        } catch (ConversionException e) {
            err.println(e.getMessage());
            return FAILED;
        } catch (IOException e) {
            err.println(e.getClass().getSimpleName() + ": " + e.getMessage());
            return FAILED;
        }
    }

    private static int report(List<String> arguments, PrintStream out) throws IOException, ArgumentException {
        if (arguments.size() != 1) {
            throw new ArgumentException("report needs one file");
        }
        out.print(RecordFile.text(records(Path.of(arguments.getFirst()))));
        return COMPLETE;
    }

    private static List<ConversionRecord> records(Path file) throws IOException {
        try (var in = new BufferedInputStream(Files.newInputStream(file))) {
            return RecordFile.read(file.toString(), in);
        }
    }

    private static int convert(List<String> arguments, PrintStream out) throws IOException, ArgumentException {
        CgmesVersion target = null;
        Path output = null;
        boolean nodes = false;
        var earlier = new ArrayList<ConversionRecord>();
        var inputs = new ArrayList<Path>();
        for (var iterator = arguments.iterator(); iterator.hasNext(); ) {
            var argument = iterator.next();
            if (argument.equals("--nodes")) {
                nodes = true;
            } else if (argument.equals("--to") || argument.equals("--output") || argument.equals("--record")) {
                if (!iterator.hasNext()) {
                    throw new ArgumentException(argument + " needs a value");
                }
                var value = iterator.next();
                switch (argument) {
                    case "--to" -> {
                        target = CgmesVersion.of(value);
                        if (target == null) {
                            throw new ArgumentException("unknown version " + value);
                        }
                    }
                    case "--output" -> output = Path.of(value);
                    default -> earlier.addAll(records(Path.of(value)));
                }
            } else if (argument.startsWith("--")) {
                throw new ArgumentException("unknown option " + argument);
            } else {
                inputs.add(Path.of(argument));
            }
        }
        if (target == null || output == null || inputs.isEmpty()) {
            throw new ArgumentException("convert needs --to, --output and one or more files");
        }
        if (nodes && target == CgmesVersion.V2_4_15) {
            throw new ArgumentException("--nodes is only for version 3.0");
        }
        if (Files.exists(output) && !(Files.isDirectory(output) && isEmpty(output))) {
            throw new ArgumentException("the output directory is not empty: " + output);
        }
        return convert(inputs, target, nodes ? Options.EXCHANGE : Options.WORKING_DATA, earlier, output.toAbsolutePath().normalize(), out);
    }

    private static boolean isEmpty(Path directory) throws IOException {
        try (var list = Files.list(directory)) {
            return list.findAny().isEmpty();
        }
    }

    private static int convert(List<Path> inputs, CgmesVersion target, Options options, List<ConversionRecord> earlier, Path output, PrintStream out)
            throws IOException {
        var archives = new ArrayList<ZipFile>();
        Files.createDirectories(output.getParent());
        // After an error, the output directory does not contain a part of the files.
        var part = Files.createDirectory(output.resolveSibling("." + output.getFileName() + "-" + ProcessHandle.current().pid()));
        try {
            var sources = new ArrayList<Source>();
            for (var input : inputs) {
                add(input, sources, archives);
            }
            if (sources.isEmpty()) {
                throw new IOException("the input contains no XML file");
            }
            var result = Delivery.convert(sources, target, options, earlier,
                    name -> new BufferedOutputStream(Files.newOutputStream(part.resolve(name), java.nio.file.StandardOpenOption.CREATE_NEW), 1 << 16),
                    Math.clamp(Runtime.getRuntime().availableProcessors(), 1, 8));
            try (var stream = new BufferedOutputStream(Files.newOutputStream(part.resolve(RECORD)))) {
                RecordFile.write(result.records(), stream);
            }
            var text = new StringBuilder(RecordFile.text(result.records()));
            result.skipped().forEach((name, reason) -> text.append("Not converted: ").append(reason).append('\n'));
            Files.writeString(part.resolve(REPORT), text);
            Files.deleteIfExists(output);
            Files.move(part, output);
            summary(result, output, out);
            return result.skipped().isEmpty() ? COMPLETE : INCOMPLETE;
        } finally {
            for (var archive : archives) {
                archive.close();
            }
            delete(part);
        }
    }

    private static void summary(Delivery.Result result, Path output, PrintStream out) {
        for (var record : result.records()) {
            var counts = new ArrayList<String>();
            for (var kind : List.of(EntryKind.LOST, EntryKind.MISSING, EntryKind.UNKNOWN, EntryKind.UNSUPPORTED, EntryKind.WARNING, EntryKind.ASSUMED)) {
                if (record.count(kind) > 0) {
                    counts.add(record.count(kind) + " " + kind);
                }
            }
            out.println(record.kind() + " " + record.file() + ": " + (counts.isEmpty() ? "no remarks" : String.join(", ", counts)));
        }
        result.skipped().forEach((name, reason) -> out.println("Not converted: " + reason));
        out.println("The details are in " + output.resolve(REPORT));
    }

    private static void add(Path input, List<Source> sources, List<ZipFile> archives) throws IOException {
        var name = input.getFileName() == null ? "" : input.getFileName().toString().toLowerCase(Locale.ROOT);
        if (Files.isDirectory(input)) {
            try (var list = Files.list(input)) {
                for (var file : list.sorted().toList()) {
                    var lower = file.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (Files.isRegularFile(file) && (lower.endsWith(".xml") || lower.endsWith(".zip"))) {
                        add(file, sources, archives);
                    }
                }
            }
        } else if (name.endsWith(".zip")) {
            ZipFile archive;
            try {
                archive = new ZipFile(input.toFile());
            } catch (ZipException e) {
                throw new ConversionException(null, input.toString(), "the ZIP file is damaged: " + e.getMessage(), e);
            }
            archives.add(archive);
            for (var entry : archive.stream().sorted(Comparator.comparing(java.util.zip.ZipEntry::getName)).toList()) {
                // Only the last part of the name. A path in an archive must not select the place of the output.
                var last = entry.getName().substring(Math.max(entry.getName().lastIndexOf('/'), entry.getName().lastIndexOf('\\')) + 1);
                if (!entry.isDirectory() && last.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                    sources.add(Source.of(last, () -> archive.getInputStream(entry)));
                }
            }
        } else {
            sources.add(Source.of(input));
        }
    }

    private static void delete(Path directory) throws IOException {
        if (Files.exists(directory)) {
            try (var list = Files.list(directory)) {
                for (var file : list.toList()) {
                    Files.delete(file);
                }
            }
            Files.delete(directory);
        }
    }
}
