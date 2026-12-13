package com.scanviewer;

import burp.api.montoya.http.message.requests.HttpRequest;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Encodes a native range probe only when its unchanged envelope proves the selected byte range. */
final class ScannerInsertionCodec {
    private record Slot(InsertionFields.Field field, CustomInsertionPoints.Position range) { }
    private record Match(Slot slot, CustomInsertionPoints.Position range) { }
    private record Envelope(int oldStart, int oldEnd, int newStart, int newEnd, int prefix, int suffix) { }
    private final HttpRequest seed;
    private final InsertionFields baseline;
    private final List<Slot> slots;

    ScannerInsertionCodec(HttpRequest original, HttpRequest seed, InsertionPlan plan) {
        this.seed = seed;
        baseline = new InsertionFields(seed);
        List<InsertionPlan.Point> points = plan.active().stream()
                .sorted(Comparator.comparingInt(point -> point.range().start())).toList();
        List<CustomInsertionPoints.Position> mapped = CustomInsertionPoints.remapAfterLogin(original, seed,
                points.stream().map(InsertionPlan.Point::range).toList());
        List<Slot> selected = new ArrayList<>();
        for (var range : mapped) {
            var field = baseline.anchor(range);
            if (switch (field.kind()) {
                case JSON, FORM, QUERY, PATH, MULTIPART_TEXT, MULTIPART_FILE -> true;
                default -> false;
            }) selected.add(new Slot(field, range));
        }
        slots = List.copyOf(selected);
    }

    HttpRequest prepare(HttpRequest probe) {
        if (slots.isEmpty() || !seed.method().equals(probe.method()) || !ScannerMacroScope.sameOrigin(seed, probe)) return probe;
        byte[] current = probe.toByteArray().getBytes();
        if (Arrays.equals(baseline.bytes, current)) return probe;
        int bodyStart = separator(current);
        int[] oldTarget = target(baseline.bytes), newTarget = target(current);
        if (bodyStart < 0 || oldTarget == null || newTarget == null) {
            if (slots.stream().anyMatch(slot -> slot.field().kind() == InsertionFields.Kind.QUERY || slot.field().kind() == InsertionFields.Kind.PATH))
                throw new IllegalStateException("The structured probe has an invalid HTTP request target.");
            return probe;
        }
        boolean samePath = Arrays.equals(baseline.bytes, oldTarget[0], pathEnd(baseline.bytes, oldTarget),
                current, newTarget[0], pathEnd(current, newTarget));
        Envelope body = samePath ? envelope(baseline.bytes, baseline.bodyOffset, baseline.bytes.length, current, bodyStart, current.length) : null;
        Envelope uri = envelope(baseline.bytes, oldTarget[0], oldTarget[1], current, newTarget[0], newTarget[1]);
        List<Match> matches = new ArrayList<>();
        for (Slot slot : slots) {
            var changed = replacementRange(baseline.bytes, slot.range(), current, slot.range().start() >= baseline.bodyOffset ? body : uri);
            if (changed != null) matches.add(new Match(slot, changed));
        }
        if (matches.size() != 1) {
            if (samePath && slots.stream().anyMatch(slot -> slot.field().kind() == InsertionFields.Kind.JSON)
                    && !validJson(current, bodyStart))
                throw new IllegalStateException("Invalid JSON probe could not be mapped to one selected insertion point.");
            boolean changedBody = !Arrays.equals(baseline.bytes, baseline.bodyOffset, baseline.bytes.length, current, bodyStart, current.length);
            if (matches.size() > 1 || samePath && changedBody && slots.stream().anyMatch(slot -> slot.field().kind() == InsertionFields.Kind.FORM
                    || slot.field().kind() == InsertionFields.Kind.MULTIPART_TEXT || slot.field().kind() == InsertionFields.Kind.MULTIPART_FILE))
                throw new IllegalStateException("The body probe could not be mapped to one selected insertion point for encoding.");
            return probe;
        }
        Match match = matches.get(0);
        byte[] payload = Arrays.copyOfRange(current, match.range().start(), match.range().end());
        var field = match.slot().field();
        if (field.kind() == InsertionFields.Kind.MULTIPART_TEXT || field.kind() == InsertionFields.Kind.MULTIPART_FILE)
            return multipart(probe, current, bodyStart, match, payload);
        byte[] encoded;
        if (field.kind() == InsertionFields.Kind.JSON) {
            if (field.type().equals("String")) encoded = changedJson(Arrays.copyOfRange(baseline.bytes,
                    match.slot().range().start(), match.slot().range().end()), payload);
            else {
                if (!match.slot().range().equals(field.range()))
                    throw new IllegalStateException("Select the entire JSON literal before scanning a Number, Boolean or Null value.");
                encoded = InsertionPayload.bytes(InsertionPayload.isUtf8(payload) ? jsonScalar(InsertionPayload.text(payload))
                        : "\"" + InsertionPayload.jsonContent(payload) + "\"");
            }
        } else encoded = percentChanged(Arrays.copyOfRange(baseline.bytes, match.slot().range().start(), match.slot().range().end()), payload);
        if (Arrays.equals(encoded, payload)) return probe;
        var point = new InsertionPlan.Point(java.util.UUID.randomUUID(), "Transport encoding", true,
                match.range(), baseline.key(field), "", "");
        HttpRequest result = CustomInsertionPoints.buildPreview(probe, point, encoded).request();
        if (field.kind() == InsertionFields.Kind.JSON && !validJson(result.toByteArray().getBytes(), separator(result.toByteArray().getBytes())))
            throw new IllegalStateException("Encoding the selected JSON value did not produce a valid JSON document.");
        return result;
    }

    static CustomInsertionPoints.Position replacementRange(InsertionFields baseline, CustomInsertionPoints.Position selected, byte[] current) {
        boolean body = selected.start() >= baseline.bodyOffset;
        int bodyStart = separator(current);
        int[] oldTarget = target(baseline.bytes), newTarget = target(current);
        if (bodyStart < 0 || oldTarget == null || newTarget == null) return null;
        if (body && !Arrays.equals(baseline.bytes, oldTarget[0], pathEnd(baseline.bytes, oldTarget),
                current, newTarget[0], pathEnd(current, newTarget))) return null;
        Envelope envelope = body ? envelope(baseline.bytes, baseline.bodyOffset, baseline.bytes.length, current, bodyStart, current.length)
                : envelope(baseline.bytes, oldTarget[0], oldTarget[1], current, newTarget[0], newTarget[1]);
        return replacementRange(baseline.bytes, selected, current, envelope);
    }

    private static CustomInsertionPoints.Position replacementRange(byte[] baseline, CustomInsertionPoints.Position selected, byte[] current, Envelope envelope) {
        if (envelope == null) return null;
        int prefix = selected.start() - envelope.oldStart(), suffix = envelope.oldEnd() - selected.end();
        if (prefix < 0 || suffix < 0 || prefix > envelope.prefix() || suffix > envelope.suffix()
                || prefix + suffix > envelope.newEnd() - envelope.newStart()) return null;
        int start = envelope.newStart() + prefix, end = envelope.newEnd() - suffix;
        if (!Arrays.equals(baseline, selected.start(), selected.end(), current, start, end))
            return new CustomInsertionPoints.Position(start, end);
        return null;
    }

    private static Envelope envelope(byte[] before, int oldStart, int oldEnd, byte[] after, int newStart, int newEnd) {
        int mismatch = Arrays.mismatch(before, oldStart, oldEnd, after, newStart, newEnd);
        int limit = Math.min(oldEnd - oldStart, newEnd - newStart);
        int prefix = mismatch < 0 ? limit : mismatch;
        int suffix = 0;
        while (suffix < limit && before[oldEnd - suffix - 1] == after[newEnd - suffix - 1]) suffix++;
        return new Envelope(oldStart, oldEnd, newStart, newEnd, prefix, suffix);
    }

    private static String jsonScalar(String value) {
        try {
            Object parsed = ExtractionRule.parseJsonDocument(value);
            if (parsed == null || parsed instanceof ExtractionRule.JsonNumber || parsed instanceof Boolean) return value;
        } catch (IllegalArgumentException ignored) { }
        return ExtractionRule.jsonLiteral(value);
    }

    /** Preserve original escapes around an appended/replaced payload, encoding only the changed text. */
    private static byte[] changedJson(byte[] original, byte[] value) {
        if (InsertionPayload.isUtf8(value)) return InsertionPayload.bytes(changedJson(InsertionPayload.text(original), InsertionPayload.text(value)));
        int prefix = 0, suffix = 0;
        while (prefix < original.length && prefix < value.length && original[prefix] == value[prefix]) prefix++;
        while (suffix < original.length - prefix && suffix < value.length - prefix
                && original[original.length - suffix - 1] == value[value.length - suffix - 1]) suffix++;
        String raw = new String(original, StandardCharsets.ISO_8859_1);
        while (prefix > 0 && (!boundary(raw, prefix, true) || prefix < original.length && (original[prefix] & 0xc0) == 0x80)) prefix--;
        while (suffix > 0 && (!boundary(raw, original.length - suffix, true) || (original[original.length - suffix] & 0xc0) == 0x80)) suffix--;
        return InsertionPayload.join(Arrays.copyOfRange(value, 0, prefix),
                InsertionPayload.bytes(InsertionPayload.jsonContent(Arrays.copyOfRange(value, prefix, value.length - suffix))),
                Arrays.copyOfRange(value, value.length - suffix, value.length));
    }

    private static String changedJson(String original, String value) {
        int prefix = 0;
        while (prefix < original.length() && prefix < value.length() && original.charAt(prefix) == value.charAt(prefix)) prefix++;
        int suffix = 0;
        while (suffix < original.length() - prefix && suffix < value.length() - prefix
                && original.charAt(original.length() - 1 - suffix) == value.charAt(value.length() - 1 - suffix)) suffix++;
        while (prefix > 0 && !boundary(original, prefix, true)) prefix--;
        while (suffix > 0 && !boundary(original, original.length() - suffix, true)) suffix--;
        String replacement = value.substring(prefix, value.length() - suffix);
        String encoded = ExtractionRule.jsonLiteral(replacement);
        encoded = encoded.substring(1, encoded.length() - 1);
        return value.substring(0, prefix) + encoded + value.substring(value.length() - suffix);
    }

    private static boolean boundary(String value, int offset, boolean json) {
        for (int i = 0; i < value.length();) {
            int length = 1;
            if (json && value.charAt(i) == '\\') length = i + 1 < value.length() && value.charAt(i + 1) == 'u' ? 6 : 2;
            else if (!json && value.charAt(i) == '%' && i + 2 < value.length()) length = 3;
            else if (Character.isHighSurrogate(value.charAt(i)) && i + 1 < value.length()) length = 2;
            if (offset > i && offset < i + length) return false;
            i += length;
        }
        return true;
    }

    private static byte[] percentChanged(byte[] original, byte[] payload) {
        int prefix = 0, suffix = 0;
        while (prefix < original.length && prefix < payload.length && original[prefix] == payload[prefix]) prefix++;
        while (suffix < original.length - prefix && suffix < payload.length - prefix
                && original[original.length - suffix - 1] == payload[payload.length - suffix - 1]) suffix++;
        String raw = new String(original, StandardCharsets.ISO_8859_1);
        while (prefix > 0 && (!boundary(raw, prefix, false) || prefix < original.length && (original[prefix] & 0xc0) == 0x80)) prefix--;
        while (suffix > 0 && (!boundary(raw, original.length - suffix, false) || (original[original.length - suffix] & 0xc0) == 0x80)) suffix--;
        String value = new String(payload, StandardCharsets.ISO_8859_1);
        String encoded = value.substring(0, prefix) + percent(Arrays.copyOfRange(payload, prefix, payload.length - suffix))
                + value.substring(payload.length - suffix);
        return encoded.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static String percent(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte b : bytes) {
            int ch = b & 255;
            if (ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9'
                    || ch == '-' || ch == '.' || ch == '_' || ch == '~') result.append((char) ch);
            else result.append('%').append("0123456789ABCDEF".charAt(ch >>> 4)).append("0123456789ABCDEF".charAt(ch & 15));
        }
        return result.toString();
    }

    private static HttpRequest multipart(HttpRequest probe, byte[] bytes, int bodyStart, Match match, byte[] payload) {
        String contentType = probe.headerValue("Content-Type");
        if (contentType == null) return probe;
        var attribute = Pattern.compile("(?i)(\\bboundary\\s*=\\s*)(?:\"([^\"]+)\"|([^;\\s]+))").matcher(contentType);
        if (!attribute.find()) return probe;
        String boundary = attribute.group(2) == null ? attribute.group(3) : attribute.group(2);
        String value = new String(payload, StandardCharsets.ISO_8859_1);
        Pattern delimiter = Pattern.compile("(?:^|\\r\\n)--" + Pattern.quote(boundary) + "(?:--)?(?:\\r\\n|$)");
        if (!delimiter.matcher(value).find()) return probe;
        String prefix = new String(bytes, bodyStart, match.range().start() - bodyStart, StandardCharsets.ISO_8859_1);
        String suffix = new String(bytes, match.range().end(), bytes.length - match.range().end(), StandardCharsets.ISO_8859_1);
        String digest;
        try { digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(Arrays.copyOfRange(bytes, bodyStart, bytes.length))).substring(0, 32); }
        catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
        String next = "sv-" + digest;
        while (value.contains(next) || prefix.contains(next) || suffix.contains(next)) next += "x";
        String old = "(?m)(?<=^|\\r\\n)--" + Pattern.quote(boundary) + "(?=--(?:\\r\\n|$)|\\r\\n)";
        String body = prefix.replaceAll(old, "--" + next) + value + suffix.replaceAll(old, "--" + next);
        var point = new InsertionPlan.Point(java.util.UUID.randomUUID(), "Multipart envelope", true,
                new CustomInsertionPoints.Position(bodyStart, bytes.length), new InsertionFields.Key(InsertionFields.Kind.BODY, "", 1, 1), "", "");
        HttpRequest result = CustomInsertionPoints.buildPreview(probe, point, body.getBytes(StandardCharsets.ISO_8859_1)).request();
        String updatedType = contentType.substring(0, attribute.start()) + attribute.group(1) + next + contentType.substring(attribute.end());
        InsertionFields parsed = new InsertionFields(result);
        var header = parsed.matches(InsertionFields.Kind.HEADER, "content-type");
        if (header.size() != 1) throw new IllegalStateException("Multipart encoding requires one Content-Type header.");
        var headerPoint = new InsertionPlan.Point(java.util.UUID.randomUUID(), "Multipart content type", true,
                header.get(0).range(), parsed.key(header.get(0)), "", "");
        return CustomInsertionPoints.buildPreview(result, headerPoint, updatedType.getBytes(StandardCharsets.UTF_8)).request();
    }

    private static boolean validJson(byte[] bytes, int start) {
        if (start < 0 || bytes.length - start > MacroValueCodec.MAX_VALUE_CHARS) return false;
        try { ExtractionRule.parseJsonDocument(utf8(Arrays.copyOfRange(bytes, start, bytes.length))); return true; }
        catch (IllegalArgumentException ignored) { return false; }
    }

    private static String utf8(byte[] bytes) {
        String value = new String(bytes, StandardCharsets.UTF_8);
        if (!Arrays.equals(bytes, value.getBytes(StandardCharsets.UTF_8)))
            throw new IllegalArgumentException("The structured JSON document is not valid UTF-8.");
        return value;
    }

    private static int separator(byte[] bytes) {
        for (int i = 0; i + 3 < bytes.length; i++)
            if (bytes[i] == '\r' && bytes[i + 1] == '\n' && bytes[i + 2] == '\r' && bytes[i + 3] == '\n') return i + 4;
        return -1;
    }

    private static int[] target(byte[] bytes) {
        int start = -1, end = -1;
        for (int i = 0; i < bytes.length && bytes[i] != '\r' && bytes[i] != '\n'; i++) if (bytes[i] == ' ') {
            if (start < 0) start = i + 1;
            else end = i;
        }
        return end > start && end + 5 < bytes.length && bytes[end + 1] == 'H' && bytes[end + 2] == 'T'
                && bytes[end + 3] == 'T' && bytes[end + 4] == 'P' && bytes[end + 5] == '/' ? new int[]{start, end} : null;
    }

    private static int pathEnd(byte[] bytes, int[] target) {
        for (int i = target[0]; i < target[1]; i++) if (bytes[i] == '?' || bytes[i] == '#') return i;
        return target[1];
    }
}
