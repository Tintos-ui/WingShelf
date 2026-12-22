package de.eaglemobile.viewer;

import org.json.JSONObject;
import java.util.Collections;

public final class LibraryRegistryTest {
    private static final String BASE = "http://192.168.3.8:41732";
    private static final String SERVER = hex("a"), FIRST = hex("b"), SECOND = hex("c");
    private static final String FIRST_TOKEN = hex("d"), SECOND_TOKEN = hex("e");
    private static final String SCOPE = hex("1");

    private static String hex(String digit) { return String.join("",Collections.nCopies(64,digit)); }

    private static JSONObject old() throws Exception {
        return new JSONObject().put("base",BASE).put("serverId",SERVER)
                .put("deviceId",FIRST).put("token",FIRST_TOKEN);
    }

    private static JSONObject status(Connection c) throws Exception {
        return new JSONObject().put("serverId",c.serverId).put("deviceId",c.deviceId)
                .put("readOnly",true).put("name","Test phone");
    }

    private interface Operation { void run() throws Exception; }
    private static void rejects(Operation op) throws Exception {
        try {
            op.run();
            throw new AssertionError("Invalid change accepted");
        } catch (java.io.IOException | org.json.JSONException expected) { }
    }

    private static LibraryRegistry restart(LibraryRegistry registry) throws Exception {
        return LibraryRegistry.decode(new JSONObject(registry.encode().toString()));
    }

    private static void migrationAndIsolation() throws Exception {
        JSONObject original = old();
        String unchanged = original.toString();
        LibraryRegistry working = LibraryRegistry.decode(original);
        Connection first = working.active();
        assert first.legacy && !first.disconnected && first.token.equals(FIRST_TOKEN);
        assert first.deviceId.equals(FIRST) && first.serverId.equals(SERVER);
        assert !first.displayName().isEmpty() && !first.displayName().contains(FIRST);
        Connection second = new Connection(BASE,SECOND_TOKEN,SERVER,SECOND);
        working.add(second);
        assert !first.displayName().equals(second.displayName());
        assert working.list().size() == 2 && working.active() == second;
        // A crash before committing the new snapshot leaves only the legacy record.
        working.encode();
        assert original.toString().equals(unchanged);
        LibraryRegistry retry = LibraryRegistry.decode(new JSONObject(unchanged));
        assert retry.list().size() == 1 && retry.active().samePairing(first);
        retry.add(second);
        retry.add(second);
        retry.rename(FIRST,"  Archive  ");
        retry.rename(SECOND,"Travel");
        LibraryRegistry persisted = restart(retry);
        assert persisted.active().deviceId.equals(SECOND) && !persisted.active().legacy;
        assert persisted.active().displayName().equals("Travel");
        assert persisted.list().size() == 2 && persisted.list().get(1).legacy;
        assert persisted.select(FIRST).displayName().equals("Archive");
        assert restart(persisted).active().token.equals(FIRST_TOKEN);
        assert persisted.list().get(1).token.equals(SECOND_TOKEN);
        rejects(() -> persisted.add(new Connection(BASE,hex("8"),SERVER,FIRST)));
        rejects(() -> persisted.add(new Connection(BASE,FIRST_TOKEN,SERVER,hex("9"))));
        rejects(() -> persisted.add(new Connection(BASE,FIRST_TOKEN,hex("6"),FIRST)));
        rejects(() -> persisted.rename(FIRST,"bad\nname"));
        rejects(() -> persisted.rename(FIRST,hex("0")+hex("0")));
        rejects(() -> persisted.remove(hex("7")));
        rejects(() -> persisted.select(hex("7")));
        assert persisted.active().displayName().equals("Archive");
        assert persisted.list().size() == 2;
    }

    private static void identityAndRevocation() throws Exception {
        LibraryRegistry registry = LibraryRegistry.decode(old());
        Connection first = registry.active();
        JSONObject oldServer = status(first);
        assert !registry.rememberStatus(first,oldServer);
        assert !first.displayName().equals("Test phone");
        rejects(() -> first.verifyStatus(status(first).put("serverId",hex("8"))));
        rejects(() -> first.verifyStatus(status(first).put("deviceId",SECOND)));
        rejects(() -> first.verifyStatus(status(first).put("libraryId","bad")));
        rejects(() -> first.verifyStatus(status(first).put("readOnly",false)));
        JSONObject authenticated = status(first).put("libraryName","Travel").put("libraryId",SCOPE);
        assert registry.rememberStatus(first,authenticated);
        assert !registry.rememberStatus(first,authenticated);
        assert first.displayName().equals("Travel");
        registry.rename(FIRST,"Landscapes");
        assert registry.rememberStatus(first,authenticated.put("libraryName","New travel"));
        assert first.displayName().equals("Landscapes");
        assert registry.rename(FIRST,"").displayName().equals("New travel");
        Connection pinned = restart(registry).active();
        assert pinned.libraryId.equals(SCOPE) && pinned.legacy;
        rejects(() -> pinned.verifyStatus(oldServer));
        rejects(() -> pinned.verifyStatus(status(first).put("libraryId",hex("2"))));
        Connection second = new Connection(BASE,SECOND_TOKEN,SERVER,SECOND);
        registry.add(second);
        rejects(() -> registry.rememberStatus(first,authenticated));
        assert registry.active() == second && second.libraryId.isEmpty();
        assert registry.rememberStatus(second,status(second).put("libraryId",hex("2")).put("libraryName","New travel"));
        assert registry.active().libraryId.equals(hex("2"));
        Connection offline = registry.disconnect(FIRST);
        assert offline.disconnected && offline.token.isEmpty() && offline.legacy;
        assert registry.active() == second;
        LibraryRegistry restored = restart(registry);
        assert restored.active().samePairing(second);
        Connection disconnected = restored.select(FIRST);
        assert disconnected.disconnected && disconnected.token.isEmpty() && disconnected.libraryId.equals(SCOPE);
        rejects(disconnected::check);
        rejects(() -> restored.rememberStatus(first,authenticated));
        rejects(() -> restored.add(first));
        assert restored.remove(FIRST).samePairing(second);
        assert restored.remove(SECOND) == null && restart(restored).list().isEmpty();
    }

    private static void malformedRecords() throws Exception {
        rejects(() -> LibraryRegistry.decode(old().put("extra","invalid")));
        rejects(() -> LibraryRegistry.decode(old().put("base","http://example.org")));
        rejects(() -> LibraryRegistry.decode(old().put("token","")));
        rejects(() -> LibraryRegistry.decode(old().put("version",2)));
        rejects(() -> LibraryRegistry.decode(new JSONObject().put("version",1)));
        for (String field : new String[]{"legacy","disconnected","token","serverId","deviceId","libraryId","label"}) {
            JSONObject data = LibraryRegistry.decode(old()).encode();
            data.getJSONArray("libraries").getJSONObject(0).remove(field);
            rejects(() -> LibraryRegistry.decode(data));
        }
        JSONObject duplicate = LibraryRegistry.decode(old()).encode();
        duplicate.getJSONArray("libraries").put(duplicate.getJSONArray("libraries").get(0));
        rejects(() -> LibraryRegistry.decode(duplicate));
        JSONObject invalid = LibraryRegistry.decode(old()).encode();
        invalid.getJSONArray("libraries").getJSONObject(0).put("disconnected",true);
        rejects(() -> LibraryRegistry.decode(invalid));
        invalid.getJSONArray("libraries").getJSONObject(0).put("disconnected",false).put("token","");
        rejects(() -> LibraryRegistry.decode(invalid));
    }

    public static void main(String[] args) throws Exception {
        migrationAndIsolation();
        identityAndRevocation();
        malformedRecords();
        System.out.println("Library migration, isolation, scope validation, selection and disconnect: PASS");
    }
}
