package de.eaglemobile.viewer;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * An ordered list of independent pairings and local stores. The first entry is the selection, so
 * the selection can never refer to a missing entry. Only deviceId owns local data.
 * Reading the original single-pairing format does not modify it.
 */
final class LibraryRegistry {
    private final ArrayList<Connection> entries = new ArrayList<>();

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Invalid library registry.");
    }

    private static String text(JSONObject record, String field) throws IOException {
        Object value = record.opt(field);
        if (!(value instanceof String)) throw new IOException("Invalid pairing field.");
        return (String) value;
    }

    static LibraryRegistry decode(JSONObject data) throws Exception {
        LibraryRegistry registry = new LibraryRegistry();
        if (!data.has("version")) {
            // The complete v0.8.11 record contains exactly these four strings.
            require(data.length() == 4);
            registry.append(new Connection(text(data,"base"), text(data,"token"),
                    text(data,"serverId"), text(data,"deviceId"), "", "", "", true, false));
            return registry;
        }
        require(Integer.valueOf(1).equals(data.opt("version")));
        JSONArray records = data.getJSONArray("libraries");
        for (int i = 0; i < records.length(); i++) {
            JSONObject item = records.getJSONObject(i);
            require(item.opt("legacy") instanceof Boolean && item.opt("disconnected") instanceof Boolean);
            Connection entry=new Connection(text(item,"base"), text(item,"token"),
                    text(item,"serverId"), text(item,"deviceId"), text(item,"libraryId"),
                    text(item,"libraryName"), text(item,"label"), item.getBoolean("legacy"),
                    item.getBoolean("disconnected"));
            if(item.has("attachedTo"))entry.attachedTo=text(item,"attachedTo");
            registry.append(entry);
        }
        return registry;
    }

    JSONObject encode() throws Exception {
        JSONArray records = new JSONArray();
        for (Connection c : entries) {
            records.put(new JSONObject().put("base",c.base).put("token",c.token)
                    .put("serverId",c.serverId).put("deviceId",c.deviceId)
                    .put("libraryId",c.libraryId).put("libraryName",c.libraryName)
                    .put("label",c.label).put("legacy",c.legacy).put("disconnected",c.disconnected)
                    .put("attachedTo",c.attachedTo));
        }
        return new JSONObject().put("version",1).put("libraries",records);
    }

    private void append(Connection c) throws IOException {
        require(Connection.secret(c.deviceId));
        require(c.attachedTo.isEmpty()||(!c.local()&&Connection.secret(c.attachedTo)&&!c.deviceId.equals(c.attachedTo)));
        if (c.local()) {
            require(!c.legacy && c.deviceId.equals(c.libraryId) && !c.libraryName.isEmpty());
        } else {
            require(Connection.validBase(c.base) && Connection.secret(c.serverId));
        }
        require(c.disconnected ? c.token.isEmpty() : Connection.secret(c.token));
        require(c.libraryId.isEmpty() || Connection.secret(c.libraryId));
        require(c.label.equals(label(c.label)) && c.libraryName.equals(label(c.libraryName)));
        for (Connection other : entries) {
            require(!other.deviceId.equals(c.deviceId));
            require(c.disconnected || !other.token.equals(c.token));
            require(!c.legacy || !other.legacy);
        }
        entries.add(c);
    }

    static String label(String value) throws IOException {
        if (value == null || value.trim().length() > 80 || value.matches("(?s).*\\p{Cc}.*"))
            throw new IOException("Use a single line of up to 80 characters.");
        return value.trim();
    }

    Connection active() { return entries.isEmpty() ? null : entries.get(0); }
    List<Connection> list() { return new ArrayList<>(entries); }

    private int index(String deviceId) throws IOException {
        for (int i = 0; i < entries.size(); i++)
            if (entries.get(i).deviceId.equals(deviceId)) return i;
        throw new IOException("Library is no longer available.");
    }

    void add(Connection connection) throws IOException {
        require(connection.local() || !connection.disconnected);
        for (Connection existing : entries) {
            if (existing.deviceId.equals(connection.deviceId)) {
                // An idempotent save must never rebind an existing storage directory.
                require(existing.samePairing(connection) && existing.libraryId.equals(connection.libraryId));
                select(existing.deviceId);
                return;
            }
        }
        append(connection);
        select(connection.deviceId);
    }

    void attach(Connection peer,Connection destination) throws IOException {
        require(destination.local()&&active()!=null&&active().samePairing(destination)&&!peer.disconnected&&!peer.local());
        peer.attachedTo=destination.deviceId;
        append(peer);
    }

    Connection select(String deviceId) throws IOException {
        Connection selected = entries.remove(index(deviceId));
        entries.add(0,selected);
        return selected;
    }

    Connection rename(String deviceId, String name) throws IOException {
        Connection c = entries.get(index(deviceId));
        c.label = label(name);
        return c;
    }

    Connection disconnect(String deviceId) throws IOException {
        int position = index(deviceId);
        Connection c = entries.get(position);
        require(!c.local());
        Connection offline = new Connection(c.base,"",c.serverId,c.deviceId,c.libraryId,
                c.libraryName,c.label,c.legacy,true);
        offline.attachedTo=c.attachedTo;
        entries.set(position,offline);
        return offline;
    }

    Connection remove(String deviceId) throws IOException {
        entries.remove(index(deviceId));
        return active();
    }

    boolean rememberStatus(Connection expected, JSONObject status) throws IOException {
        Connection current = active();
        require(current != null && current.samePairing(expected));
        current.verifyStatus(status);
        String id = status.optString("libraryId","");
        String name = status.optString("libraryName","").trim();
        if (id.isEmpty() || name.isEmpty()) name = current.libraryName;
        if (current.libraryId.equals(id) && current.libraryName.equals(name)) return false;
        current.libraryName = label(name);
        current.libraryId = id;
        return true;
    }
}
