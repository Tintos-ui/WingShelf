package de.eaglemobile.viewer;

/** Resolve one explicit selection after the storage and network callbacks settle. */
enum LibraryOpening {
    WAIT, STATUS, LIVE, OFFLINE;

    static LibraryOpening decide(boolean storageReady,boolean checking,boolean online,
                                 boolean complete,boolean invalidPairing,boolean warning){
        if(invalidPairing||warning)return STATUS;
        if(!storageReady||checking)return WAIT;
        if(online)return LIVE;
        return complete?OFFLINE:STATUS;
    }
}
