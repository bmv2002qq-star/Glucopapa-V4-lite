package org.glukopapa.v4.lite.working;

import android.content.res.AssetManager;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Immutable reference labels only. No persistence, portions or calculation inputs. */
final class ReferenceFoodCatalogue {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_RESULTS = 40;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,95}");
    private static final String SOURCE_REVISION =
            "0b52de6722c36e957dd096fcf4dbf1f86ac4f33b498f8c3fb1cfba89746c4b50";
    record Row(String id, String name, String category, String venueName, String source) {}
    private record Indexed(Row row, String key) {}
    private final List<Indexed> products, menus;
    private ReferenceFoodCatalogue(List<Indexed> products, List<Indexed> menus) {
        this.products = List.copyOf(products);
        this.menus = List.copyOf(menus);
    }
    static ReferenceFoodCatalogue load(AssetManager assets) throws IOException {
        try (var in = assets.open("reference-catalog.json")) {
            var buffer = new ByteArrayOutputStream();
            byte[] block = new byte[8192];
            int n;
            while ((n = in.read(block)) != -1) {
                if (n > MAX_BYTES - buffer.size()) throw new IOException("Catalogue exceeds size limit");
                buffer.write(block, 0, n);
            }
            try {
                return parse(new JSONObject(StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(buffer.toByteArray())).toString()));
            } catch (JSONException invalid) {
                throw new IOException("Invalid reference catalogue", invalid);
            }
        }
    }
    private static ReferenceFoodCatalogue parse(JSONObject root) throws JSONException, IOException {
        String rev = field(root, "version");
        if (root.length() != 3 || !SOURCE_REVISION.equals(rev))
            throw new IOException("Invalid catalogue revision");
        JSONArray places = root.getJSONArray("venues"), items = root.getJSONArray("items");
        if (places.length() > 1000 || items.length() == 0 || items.length() > 20000)
            throw new IOException("Invalid catalogue size");
        var venues = new HashMap<String, String>();
        for (int i = 0; i < places.length(); i++) {
            JSONObject p = places.getJSONObject(i);
            String id = field(p, "id");
            if (!ID.matcher(id).matches() || venues.putIfAbsent(id, field(p, "name")) != null)
                throw new IOException("Invalid or duplicate venue");
        }
        var seen = new HashSet<String>();
        var products = new ArrayList<Indexed>();
        var menus = new ArrayList<Indexed>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject p = items.getJSONObject(i);
            String id = field(p, "id");
            if (!ID.matcher(id).matches() || !seen.add(id) || !rev.equals(field(p, "catalogRevision"))
                    || !"reference_unverified".equals(field(p, "verificationStatus"))
                    || !"APPROVED".equals(field(p, "ownerCatalogApproval"))
                    || p.get("allergens") != JSONObject.NULL
                    || (p.has("ingredientsKnown") && !Boolean.FALSE.equals(p.get("ingredientsKnown"))))
                throw new IOException("Invalid reference card");
            String kind = field(p, "kind"), venue = "";
            if ("venue_item".equals(kind)) {
                venue = venues.get(field(p, "venueId"));
                if (venue == null) throw new IOException("Unknown venue");
            } else if (!"product".equals(kind) || p.get("venueId") != JSONObject.NULL) {
                throw new IOException("Invalid reference card kind");
            }
            Row row = new Row(id, field(p, "name"), field(p, "category"), venue, field(p, "source"));
            (venue.isEmpty() ? products : menus).add(new Indexed(row,
                    normalize(row.name() + " " + row.category() + " " + row.venueName())));
        }
        return new ReferenceFoodCatalogue(products, menus);
    }
    List<Row> search(boolean venueItems, String text, int limit) {
        if (text == null || text.isBlank() || text.length() > 120 || limit < 1 || limit > MAX_RESULTS)
            return List.of();
        String[] words = normalize(text.strip()).split("\\s+");
        var result = new ArrayList<Row>();
        for (Indexed indexed : venueItems ? menus : products) {
            boolean match = true;
            for (String word : words) if (!indexed.key().contains(word)) { match = false; break; }
            if (match) result.add(indexed.row());
            if (result.size() == limit) break;
        }
        return List.copyOf(result);
    }
    private static String normalize(String text) { return text.toLowerCase(Locale.ROOT).replace('ё', 'е'); }
    private static String field(JSONObject object, String key) throws JSONException, IOException {
        Object v = object.get(key);
        if (!(v instanceof String s) || s.isBlank() || s.length() > 8192 || s.indexOf(0) >= 0)
            throw new IOException("Missing or invalid reference text");
        return s;
    }
}
