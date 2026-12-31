package de.eaglemobile.viewer;

import static de.eaglemobile.viewer.LibraryOpening.*;

public final class LibraryOpeningTest {
    public static void main(String[] args){
        assert decide(false,false,false,true,false,false)==WAIT;
        assert decide(true,true,false,true,false,false)==WAIT;
        assert decide(true,false,true,true,false,false)==LIVE;
        assert decide(true,false,false,true,false,false)==OFFLINE;
        assert decide(true,false,false,false,false,false)==STATUS;
        assert decide(true,false,false,true,true,false)==STATUS;
        assert decide(true,false,true,true,false,true)==STATUS;
        assert decide(true,false,true,false,false,false)==LIVE;
    }
}
