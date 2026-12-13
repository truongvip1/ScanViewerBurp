package com.scanviewer;

import burp.api.montoya.http.message.requests.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Offline wire-format checks only; no requests are sent. */
public final class UrlInsertionEncodingRegression {
    public static void main(String[] args) throws Exception {
        var previous = RegressionTests.installTestMontoyaFactory();
        try {
            wireValues(); escapeBoundaries(); decodedLayers();
            System.out.println("URL insertion encoding checks passed (query/path/form, existing escapes, raw/binary bytes, escape boundaries, idempotence and explicit nested layers).");
        } finally { RegressionTests.restoreTestMontoyaFactory(previous); }
    }

    private static void wireValues() {
        String[][] values = {
                {"a%20b", "a%20b"}, {"%2f%2F", "%2f%2F"},
                {"%252F", "%252F"}, {"%252520", "%252520"},
                {"%2B%25%26%3D", "%2B%25%26%3D"},
                {"%FF%00%C3%A9", "%FF%00%C3%A9"},
                {"a b", "a%20b"}, {"x/y?z#k", "x%2Fy%3Fz%23k"},
                {"x&y=z", "x%26y%3Dz"}, {"x+y", "x%2By"},
                {"100%", "100%25"}, {"%Q1%2", "%25Q1%252"},
                {"a%20b &%Q1é", "a%20b%20%26%25Q1%C3%A9"}
        };
        for (var kind : List.of(InsertionFields.Kind.QUERY, InsertionFields.Kind.PATH, InsertionFields.Kind.FORM)) {
            for (var value : values) verify(kind, "old", value[0].getBytes(StandardCharsets.UTF_8), value[1]);
            verify(kind, "old", new byte[]{(byte) 0xff, 0, '&', '%', '2', 'F'}, "%FF%00%26%2F");
        }
    }

    private static void escapeBoundaries() {
        String[][] values = {
                {"F", "%2F", "%2F"}, {"2F", "%2F", "%2F"},
                {"2", "%252", "%252"}, {"a2F", "a%2F", "a%2F"},
                {"%2Fold", "%2Fnew%20", "%2Fnew%20"},
                {"old%20end", "new%20end", "new%20end"},
                {"a%2fb+q", "a%2fb+q%20x", "a%2fb+q%20x"},
                {"a%2Fb", "a%252Fb", "a%252Fb"},
                {"%2F", "%2F%", "%2F%25"}, {"", "%20", "%20"}
        };
        for (var kind : List.of(InsertionFields.Kind.QUERY, InsertionFields.Kind.PATH, InsertionFields.Kind.FORM))
            for (var value : values) verify(kind, value[0], value[1].getBytes(StandardCharsets.UTF_8), value[2]);
    }

    private static void verify(InsertionFields.Kind kind, String original, byte[] replacement, String expected) {
        HttpRequest seed = fixture(kind, original);
        var fields = new InsertionFields(seed);
        var field = kind == InsertionFields.Kind.PATH ? fields.matches(kind, "2/2").get(0) : fields.matches(kind, "q").get(0);
        var point = InsertionPlan.Point.detected(fields, field);
        var plan = InsertionPlan.defaults(seed).withPoints(List.of(point));
        var codec = new ScannerInsertionCodec(seed, seed, plan);
        HttpRequest probe = CustomInsertionPoints.buildPreview(seed, point, replacement).request();
        HttpRequest actual = codec.prepare(probe);
        var after = new InsertionFields(actual);
        var changed = after.resolve(fields.key(field));
        check(changed != null && after.utf8(changed.range()).equals(expected),
                kind + " / " + original + " should produce " + expected + ": " + actual);
        check(actual.toString().contains("keep=a%2fb+z") && actual.toString().contains("X-Keep: %2F"),
                "Unselected fields must retain exact escape spelling.");
        check(codec.prepare(actual).toString().equals(actual.toString()), "A second wire pass must not encode again: " + actual);
    }

    private static void decodedLayers() {
        String raw = "{\"id\":\"old\",\"keep\":\"a/b\"}";
        String replacement = "%2F /+é";
        for (var kind : List.of(InsertionFields.Kind.QUERY, InsertionFields.Kind.PATH, InsertionFields.Kind.FORM)) {
            String outer = kind == InsertionFields.Kind.PATH ? "PERCENT" : "FORM";
            String encoded = MacroValueCodec.encode(raw, outer + ",BASE64");
            HttpRequest seed = fixture(kind, encoded);
            var fields = new InsertionFields(seed);
            var field = kind == InsertionFields.Kind.PATH ? fields.matches(kind, "2/2").get(0) : fields.matches(kind, "q").get(0);
            var steps = List.of(DecodedInsertionPath.Step.codec(outer), DecodedInsertionPath.Step.codec("BASE64"),
                    new DecodedInsertionPath.Step("JSON", "$[\"id\"]", 1, 1));
            var point = InsertionPlan.Point.detected(fields, field).withEncoding(DecodedInsertionPath.FORMAT, DecodedInsertionPath.serialize(steps));
            var built = DecodedInsertionPath.build(seed, seed, point, replacement.getBytes(StandardCharsets.UTF_8));
            check(new String(DecodedInsertionPath.readBytes(seed, built, point), StandardCharsets.UTF_8).equals(replacement),
                    "Explicit transport/Base64/JSON layers must round trip the logical payload unchanged.");
            String transportValue = new InsertionFields(built).utf8(new InsertionFields(built).resolve(fields.key(field)).range());
            String json = MacroValueCodec.decode(transportValue, outer + ",BASE64");
            check(((java.util.Map<?, ?>) ExtractionRule.parseJsonDocument(json)).get("keep").equals("a/b"),
                    "A decoded field replacement must not change siblings.");
        }
        var layers = List.of(DecodedInsertionPath.Step.codec("PERCENT"), DecodedInsertionPath.Step.codec("PERCENT"));
        check(DecodedInsertionPath.replace("%252Fold", layers, "/new").equals("%252Fnew"),
                "Two explicit URL layers must remain two layers.");
        check(DecodedInsertionPath.replace("%2Fold", List.of(DecodedInsertionPath.Step.codec("PERCENT")), "%2Fnew").equals("%252Fnew"),
                "A literal percent sequence in a logical decoded value still needs transport escaping.");
    }

    private static HttpRequest fixture(InsertionFields.Kind kind, String value) {
        String target = kind == InsertionFields.Kind.PATH ? "/items/" + value + "?keep=a%2fb+z" : "/items?q=" + value + "&keep=a%2fb+z";
        String body = kind == InsertionFields.Kind.FORM ? "q=" + value + "&keep=a%2fb+z" : "";
        if (kind == InsertionFields.Kind.FORM) target = "/items?keep=a%2fb+z";
        return RegressionTests.request((kind == InsertionFields.Kind.FORM ? "POST" : "GET") + " " + target + " HTTP/1.1\r\nHost: example.test\r\nX-Keep: %2F\r\n"
                + (kind == InsertionFields.Kind.FORM ? "Content-Type: application/x-www-form-urlencoded\r\n" : "") + "\r\n" + body);
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
