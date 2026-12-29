package jquant.cli;

import ch.qos.logback.classic.Level;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonPointer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.slf4j.LoggerFactory;
import org.springframework.web.server.ResponseStatusException;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeoutException;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Offline, one-shot and streaming entry point. The web application has a separate main class. */
public final class JQuantCli {
    private static final String HELP = """
            JQuant CLI | offline pricing and risk | JSON on stdout
            Usage:
              jquant list [--schemas]
              jquant describe TOOL
              jquant example TOOL [PRESET]
              jquant run TOOL [--input FILE|- | --json OBJECT | --preset ID] [--set /path=JSON]...
              jquant batch [--input FILE|-]

            Single responses accept --pretty and --select /json/pointer.
            Input defaults to UTF-8 stdin. Rates are decimals. Presets are demo data.
            Batch reads one JSON object per line with id, tool and either input or preset.
            Example:
              jquant run futures.cgb --preset T --set /repoRate=0.015
              jquant example curve.cny FR007 | jquant run curve.cny
            Exit codes: 0 success, 2 input, 3 calculation, 4 I/O, 5 partial batch failure.
            """;
    private static final int LIMIT = 4 * 1024 * 1024;
    static final ObjectMapper JSON = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .build();

    private final ToolCatalog catalog;
    private final Validator validator;

    JQuantCli(ToolCatalog catalog, Validator validator) {
        this.catalog = catalog;
        this.validator = validator;
    }

    public static void main(String[] args) {
        // Keep legacy library diagnostics and logging off the machine-readable channel.
        PrintStream stdout = System.out;
        System.setOut(System.err);
        if (LoggerFactory.getLogger("ROOT") instanceof ch.qos.logback.classic.Logger root) root.setLevel(Level.OFF);
        var out = new PrintWriter(stdout, true, UTF_8);
        var err = new PrintWriter(System.err, true, UTF_8);
        int status;
        if (args.length == 0 || List.of("help", "--help", "-h").contains(args[0])) {
            out.print(HELP);
            out.flush();
            return;
        }
        if ("--version".equals(args[0])) {
            out.println("JQuant " + JQuantCli.class.getPackage().getImplementationVersion());
            return;
        }
        try (var validation = Validation.buildDefaultValidatorFactory();
             var tools = new ToolCatalog(JSON, validation.getValidator())) {
            status = new JQuantCli(tools, validation.getValidator()).execute(args, System.in, out, err);
        } catch (Exception e) {
            status = failure(err, e);
        }
        System.exit(status);
    }

    int execute(String[] args, InputStream stdin, PrintWriter out, PrintWriter err) {
        try {
            var a = new ArrayList<>(Arrays.asList(args));
            boolean pretty = a.remove("--pretty");
            String action = take(a, "command");
            if ("batch".equals(action)) {
                if (pretty) throw new IllegalArgumentException("Batch requires one JSON response per line");
                String file = inputPath(a);
                end(a);
                try (var stream = open(file, stdin)) {
                    return batch(stream, out);
                }
            }
            int selectAt = a.indexOf("--select");
            String selection = null;
            if (selectAt >= 0) {
                a.remove(selectAt);
                if (selectAt == a.size()) throw new IllegalArgumentException("Missing output JSON Pointer");
                selection = a.remove(selectAt);
                JsonPointer.compile(selection);
            }
            Object result;
            if ("list".equals(action)) {
                boolean schemas = a.remove("--schemas");
                end(a);
                result = catalog.all().stream().map(t -> metadata(t, schemas)).toList();
            } else {
                if (!Set.of("describe", "example", "run").contains(action))
                    throw new IllegalArgumentException("Unknown command " + action + ". Run jquant --help");
                var tool = catalog.get(take(a, "tool"));
                result = switch (action) {
                    case "describe" -> describe(tool);
                    case "example" -> catalog.example(tool, a.isEmpty() ? null : a.remove(0));
                    default -> run(tool, a, stdin);
                };
                end(a);
            }
            if (selection != null) {
                var selected = JSON.valueToTree(result).at(selection);
                if (selected.isMissingNode()) throw new IllegalArgumentException("Unknown output path " + selection);
                result = selected;
            }
            out.println((pretty ? JSON.writerWithDefaultPrettyPrinter() : JSON.writer()).writeValueAsString(result));
            return out.checkError() ? 4 : 0;
        } catch (Exception e) {
            return failure(err, e);
        }
    }

    private ObjectNode metadata(ToolCatalog.Tool<?> tool, boolean schemas) {
        ObjectNode info = JSON.createObjectNode().put("name", tool.name()).put("description", tool.description());
        if (schemas) info.set("inputSchema", InputSchema.of(tool.inputType()));
        return info;
    }

    private ObjectNode describe(ToolCatalog.Tool<?> tool) {
        var info = metadata(tool, true);
        var presets = info.putArray("presets");
        for (var preset : catalog.presets(tool)) {
            presets.addObject().put("id", preset.required("id").asText()).put("name", preset.required("name").asText());
        }
        info.set("example", catalog.example(tool, null));
        return info;
    }

    private Object run(ToolCatalog.Tool<?> tool, List<String> args, InputStream stdin) throws IOException {
        String source = null;
        String value = null;
        var edits = new ArrayList<String>();
        while (!args.isEmpty()) {
            String flag = args.remove(0);
            if ("--set".equals(flag)) edits.add(take(args, "JSON Pointer=value"));
            else if (List.of("--json", "--input", "--preset").contains(flag)) {
                if (source != null) throw new IllegalArgumentException("Choose only one input source");
                source = flag;
                value = take(args, flag + " argument");
            } else throw new IllegalArgumentException("Unexpected option " + flag);
        }
        JsonNode request;
        if ("--preset".equals(source)) request = catalog.example(tool, value);
        else if ("--json".equals(source)) request = JSON.readTree(value);
        else try (var stream = open(value, stdin)) {
            byte[] data = stream.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IllegalArgumentException("Input exceeds 4 MiB");
            request = JSON.readTree(data);
        }
        for (var edit : edits) replace(request, edit);
        return calculate(tool, request);
    }

    private static void replace(JsonNode input, String edit) throws IOException {
        int separator = edit.indexOf('=');
        if (!edit.startsWith("/") || separator < 2)
            throw new IllegalArgumentException("Expected --set /existing/path=JSON");
        JsonPointer pointer = JsonPointer.compile(edit.substring(0, separator));
        if (input.at(pointer).isMissingNode()) throw new IllegalArgumentException("Unknown input path " + pointer);
        var value = JSON.readTree(edit.substring(separator + 1));
        if (value.isMissingNode()) throw new IllegalArgumentException("Missing JSON value for " + pointer);
        var parent = input.at(pointer.head());
        if (parent instanceof ObjectNode object) object.set(pointer.last().getMatchingProperty(), value);
        else ((ArrayNode) parent).set(pointer.last().getMatchingIndex(), value);
    }

    private <T> Object calculate(ToolCatalog.Tool<T> tool, JsonNode request) throws IOException {
        if (request == null || !request.isObject()) throw new IllegalArgumentException("Expected a JSON request object");
        T input = JSON.treeToValue(request, tool.inputType());
        var violations = validator.validate(input);
        if (!violations.isEmpty()) {
            String first = violations.stream().map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted().findFirst().orElseThrow();
            throw new IllegalArgumentException(first);
        }
        return tool.calculate().apply(input);
    }

    // Read a bounded line at a time. Do not buffer the next command before flushing this response.
    private int batch(InputStream stream, PrintWriter out) throws IOException {
        BufferedInputStream in = new BufferedInputStream(stream);
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int lineNo = 0;
        boolean failed = false;
        int ch;
        do {
            line.reset();
            while ((ch = in.read()) != -1 && ch != '\n') {
                if (line.size() <= LIMIT) line.write(ch);
            }
            if (ch == -1 && line.size() == 0) break;
            ObjectNode reply = JSON.createObjectNode().put("line", ++lineNo);
            try {
                if (line.size() > LIMIT) throw new IllegalArgumentException("Line exceeds 4 MiB");
                JsonNode job = JSON.readTree(line.toByteArray());
                if (job.isMissingNode()) continue;
                if (!job.isObject()) throw new IllegalArgumentException("Expected a batch object");
                if (job.has("id")) {
                    JsonNode id = job.get("id");
                    if (!id.isTextual() && !id.isIntegralNumber())
                        throw new IllegalArgumentException("Expected string or integer id");
                    reply.set("id", id);
                }
                var fields = job.fieldNames();
                while (fields.hasNext()) {
                    String key = fields.next();
                    if (!Set.of("id", "tool", "input", "preset").contains(key))
                        throw new IllegalArgumentException("Unknown batch field " + key);
                }
                var tool = catalog.get(job.path("tool").asText());
                if (job.has("input") == job.has("preset") || job.has("preset") && !job.get("preset").isTextual())
                    throw new IllegalArgumentException("Supply either input or a preset ID");
                var request = job.has("input") ? job.get("input") : catalog.example(tool, job.get("preset").asText());
                reply.set("result", JSON.valueToTree(calculate(tool, request)));
            } catch (Exception e) {
                failed = true;
                reply.set("error", error(e));
            }
            out.println(JSON.writeValueAsString(reply));
            if (out.checkError()) return 4;
        } while (ch != -1);
        return failed ? 5 : 0;
    }

    private static InputStream open(String file, InputStream stdin) throws IOException {
        return file == null || file.equals("-") ? stdin : Files.newInputStream(Path.of(file));
    }

    private static String inputPath(List<String> args) {
        if (args.isEmpty()) return "-";
        if (!"--input".equals(args.remove(0))) throw new IllegalArgumentException("Expected --input FILE|-");
        return take(args, "input file");
    }

    private static String take(List<String> args, String label) {
        if (args.isEmpty()) throw new IllegalArgumentException("Missing " + label);
        return args.remove(0);
    }

    private static void end(List<String> args) {
        if (!args.isEmpty()) throw new IllegalArgumentException("Unexpected argument " + args.get(0));
    }

    private static ObjectNode error(Exception e) {
        int status;
        String message = e.getMessage();
        if (e instanceof JsonProcessingException json) {
            status = 2;
            message = json.getOriginalMessage();
            if (e instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
                StringBuilder path = new StringBuilder();
                for (var part : mapping.getPath())
                    path.append('/').append(part.getFieldName() == null ? part.getIndex() : part.getFieldName());
                message = path + " " + message;
            }
        } else if (e instanceof ResponseStatusException response) {
            status = 2;
            message = response.getReason();
        } else if (e instanceof IllegalArgumentException) status = 2;
        else if (e instanceof IOException) status = 4;
        else status = 3;
        String code = switch (status) {
            case 2 -> "INVALID_INPUT";
            case 4 -> "IO_ERROR";
            default -> e.getCause() instanceof TimeoutException ? "TIMEOUT" : "CALCULATION_FAILED";
        };
        if (message == null || message.isBlank()) message = code;
        return JSON.createObjectNode().put("code", code).put("exitCode", status)
                .put("message", message.substring(0, Math.min(message.length(), 1000)));
    }

    private static int failure(PrintWriter err, Exception e) {
        var details = error(e);
        err.println(JSON.createObjectNode().set("error", details).toString());
        return details.get("exitCode").intValue();
    }
}
