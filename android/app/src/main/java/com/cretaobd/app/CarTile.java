package com.cretaobd.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One tile on the car screen, or a page or folder of them, as the dashboard describes it (carPages in car.js). */
final class CarTile {
    private static final int MAX = 60, DEEP = 3;
    /** The pages: replaced as a whole when the dashboard sends new ones. */
    static volatile List<CarTile> pages = Collections.emptyList();
    /** The phone's theme: background, panel, track, text, muted, ok, warn, bad. Empty = the car screen's own. */
    static volatile String theme = "";

    final String id, title, sub, kind, value, unit, colour;     // kind: speed, gauge, number, icon, folder, view or table
    final String icon, group;                                   // group: the heading it stands under
    final boolean row;                                          // a full-width line instead of a picture tile
    final float part, red;                                      // 0 to 1; NaN = none
    final List<CarTile> items;
    final List<CarTile> cells;                                  // the live figures of the large view: of a view (gauges), a table (lines), or one gauge

    private CarTile(JSONObject o, int depth) {
        id = o.optString("id"); title = o.optString("t"); sub = o.optString("s"); kind = o.optString("k", "number");
        value = o.optString("v"); unit = o.optString("u"); colour = o.optString("c");
        icon = o.optString("i"); group = o.optString("g"); row = o.optInt("row") == 1;
        part = (float) o.optDouble("p"); red = (float) o.optDouble("z");
        items = depth < DEEP ? list(o.optJSONArray("items"), depth + 1) : Collections.emptyList();
        cells = depth < DEEP ? list(o.optJSONArray("cells"), depth + 1) : Collections.emptyList();
    }

    static List<CarTile> list(JSONArray a, int depth) {
        List<CarTile> l = new ArrayList<>();
        for (int i = 0; a != null && i < a.length() && i < MAX; i++) if (a.optJSONObject(i) != null) l.add(new CarTile(a.optJSONObject(i), depth));
        return l;
    }

    static void accept(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        List<CarTile> l = list(o.optJSONArray("pages"), 0);
        theme = o.optString("theme");
        pages = l;
    }

    /** For the large view, where the title stands alone. */
    String headline() { return value.isEmpty() || "icon".equals(kind) || folder() ? title : title + " " + shown(); }
    String shown() { return value + (unit.isEmpty() || "%".equals(unit) ? "" : " ") + unit; }
    /** Everything the large picture shows. */
    String look() {
        StringBuilder b = new StringBuilder(kind).append(title).append(value).append(unit).append(colour).append(icon).append(part);
        for (CarTile c : cells) b.append('/').append(c.look());
        return b.toString();
    }
    /** Shown as a symbol in a list, because its figures change all the time. */
    boolean symbol() { return "speed".equals(kind) || "view".equals(kind) || "table".equals(kind); }
    boolean folder() { return "folder".equals(kind); }

    /** The page or folder with this id, or the tile. */
    static CarTile find(List<CarTile> in, String id) {
        for (CarTile t : in) {
            if (t.id.equals(id)) return t;
            CarTile f = find(t.items, id);
            if (f != null) return f;
        }
        return null;
    }
    /** The list that holds this tile, for next and previous. */
    static List<CarTile> around(List<CarTile> in, String id) {
        for (CarTile t : in) {
            if (t.id.equals(id)) return in;
            List<CarTile> f = around(t.items, id);
            if (f != null) return f;
        }
        return null;
    }
}
