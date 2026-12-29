package jquant.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.charset.StandardCharsets.UTF_8;
import static jquant.cli.JQuantCli.JSON;
import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JQuantCliTest {
    private final ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
    private final ToolCatalog catalog = new ToolCatalog(JSON, factory.getValidator());
    private final JQuantCli cli = new JQuantCli(catalog, factory.getValidator());

    @AfterAll void close() {
        catalog.close();
        factory.close();
    }

    private record Response(int status, String stdout, String stderr) {}

    private Response call(String input, String... args) {
        var out = new StringWriter();
        var err = new StringWriter();
        int status = cli.execute(args, new ByteArrayInputStream(input.getBytes(UTF_8)),
                new PrintWriter(out, true), new PrintWriter(err, true));
        return new Response(status, out.toString(), err.toString());
    }

    private JsonNode ok(String input, String... args) throws Exception {
        var response = call(input, args);
        assertEquals(0, response.status, String.join(" ", args) + " " + response.stderr);
        assertEquals("", response.stderr);
        return JSON.readTree(response.stdout);
    }

    @Test void catalogAndAllBundledPresetsRoundTrip() throws Exception {
        var tools = ok("", "list", "--schemas");
        assertEquals(21, tools.size());
        for (var t : tools) {
            String name = t.get("name").asText();
            var description = ok("", "describe", name);
            assertEquals(t.get("inputSchema"), description.get("inputSchema"));
            assertTrue(description.get("example").isObject());
            assertFalse(description.get("presets").isEmpty());
            for (var p : description.get("presets")) {
                String id = p.get("id").asText();
                var request = ok("", "example", name, id);
                var result = ok(request.toString(), "run", name);
                assertTrue(result.isObject() && !result.isEmpty(), name + " " + id);
            }
        }
    }

    @Test void presetEditsAndOutputSelection() throws Exception {
        var irr = ok("", "run", "futures.cgb", "--preset", "T", "--set", "/repoRate=0.015",
                "--select", "/deliveries/2/impliedRepo");
        assertEquals(.018940890398232, irr.doubleValue(), 1e-11);
        var rate = ok("", "run", "curve.cny", "--preset", "FR007", "--set", "/quotes/0/rate=0.0145",
                "--select", "/nodes/0/parRate", "--pretty");
        assertEquals(.0145, rate.doubleValue());
        assertEquals(.0141, ok("", "example", "curve.cny").at("/quotes/0/rate").doubleValue());
    }

    @Test void fileInputAndJsonArgument(@TempDir Path dir) throws Exception {
        var file = dir.resolve("curve request.json");
        String request = ok("", "example", "curve.cny", "SHIBOR_3M").toString();
        Files.writeString(file, "\ufeff" + request);
        var fromFile = ok("", "run", "curve.cny", "--input", file.toString());
        assertEquals(360, fromFile.path("forwardBasis").asInt());
        assertEquals(fromFile, ok("", "run", "curve.cny", "--json", request));
        assertEquals(4, call("", "run", "curve.cny", "--input", dir.resolve("missing").toString()).status);
    }

    @Test void portfolioCanReplayWithinOneWorker() throws Exception {
        var portfolio = (ObjectNode) ok("", "example", "portfolio.risk");
        var snapshot = portfolio.remove("snapshot");
        var id = ok(snapshot.toString(), "run", "market.snapshot").required("snapshotId");
        portfolio.set("snapshotId", id);
        var result = ok(portfolio.toString(), "run", "portfolio.risk", "--set", "/quoteRisk=true");
        assertEquals(1052639.29, result.at("/result/total/npv").doubleValue(), .005);
        assertEquals(6.98, result.at("/result/total/pnl/QUOTE:USD:5Y").doubleValue(), .005);
    }

    @Test void invalidInputsFailClosedWithEmptyStdout() throws Exception {
        for (String input : new String[]{"", "null", "{}", "{", "{} {}", "{\"quotes\":1,\"quotes\":2}",
                "{\"tradeDate\":\"2026-05-18\",\"index\":\"FR007\",\"quotes\":[{\"months\":3.5,\"rate\":0.014}]}"}) {
            var response = call(input, "run", "curve.cny");
            assertEquals(2, response.status, input);
            assertTrue(response.stdout.isEmpty());
            assertEquals("INVALID_INPUT", JSON.readTree(response.stderr).at("/error/code").asText());
        }
        var demo = (ObjectNode) ok("", "example", "fx.forward");
        demo.remove("usdCurve");
        assertEquals(2, call(demo.toString(), "run", "fx.forward").status);
        demo.put("typo", 123);
        assertTrue(call(demo.toString(), "run", "fx.forward").stderr.contains("typo"));
        assertEquals(2, call("", "run", "bond.fixed", "--preset", "ust-5y", "--set", "/faceAmount=-1").status);
        assertEquals(2, call("", "run", "curve.cny", "--preset", "FR007", "--set", "/quotes/50/rate=0").status);
        assertEquals(2, call("", "run", "unknown").status);
        assertEquals(2, call("", "run", "curve.cny", "--input", "-", "--json", "{}").status);
        assertEquals(2, call("", "example", "futures.cgb", "ZZ").status);
    }

    @Test void batchKeepsOrderAndContinuesAfterErrors() throws Exception {
        String lines = """
                {"id":"一","tool":"curve.cny","preset":"FR007"}
                {
                {"id":2,"tool":"futures.cgb","input":{}}
                {"id":3,"tool":"futures.cgb","preset":"TF"}
                """;
        var response = call(lines, "batch");
        assertEquals(5, response.status);
        assertTrue(response.stderr.isEmpty());
        var results = response.stdout.lines().toList();
        assertEquals(4, results.size());
        assertEquals("一", JSON.readTree(results.get(0)).path("id").asText());
        assertTrue(JSON.readTree(results.get(1)).has("error"));
        assertEquals(2, JSON.readTree(results.get(2)).path("id").intValue());
        assertEquals("TF-B", JSON.readTree(results.get(3)).at("/result/ctd").asText());
    }
}
