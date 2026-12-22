package de.eaglemobile.viewer;

public final class SyncPolicyTest {
    public static void main(String[] args) {
        SyncPolicy manual = new SyncPolicy(), active = new SyncPolicy();
        manual.opened(); manual.online(); manual.edited(); manual.offline(); manual.online();
        assert !manual.due(10000000);
        active.configure(false, true, false);
        active.opened(); active.online();
        assert !active.due(1) : "Initial connection is not a reconnect";
        active.offline(); active.offline(); active.online(); active.online();
        assert active.due(100);
        active.started(100);
        active.online(); active.edited();
        assert !active.due(500000);
        active.configure(true, false, false);
        assert !active.due(500001);
        active.opened();
        assert active.due(500002);
        active.started(500002); active.offline(); active.online();
        assert !active.due(500003);
        active.configure(false, false, true);
        assert !active.due(620001);
        assert active.due(620002);
        active.started(620002); active.edited();
        assert active.due(620003);
        active.configure(false, false, false);
        assert !active.due(620004);
        assert !manual.due(9999999);
        assert !SyncPolicy.held(5000, 5399, 400);
        assert SyncPolicy.held(5000, 5400, 400);
        assert SyncPolicy.held(5000, 8000, 1500);
        for (int mask=0;mask<32;mask++) {
            boolean allowed = SyncPolicy.allowImports((mask&1)>0,(mask&2)>0,(mask&4)>0,(mask&8)>0,(mask&16)>0);
            assert allowed == (mask==31) : "Only confirmed manual imports with both grants";
        }
    }
}
