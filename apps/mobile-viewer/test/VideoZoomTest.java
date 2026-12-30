package de.eaglemobile.viewer;

public final class VideoZoomTest {
    public static void main(String[] args){
        assert VideoZoom.scale(Double.NaN)==1;
        assert VideoZoom.scale(Double.POSITIVE_INFINITY)==1;
        assert VideoZoom.scale(-1)==1;
        assert VideoZoom.scale(12)==5;
        assert VideoZoom.scale(1.5)==1.5f;
        assert VideoZoom.pan(1,400,900,.7)==0;
        assert VideoZoom.pan(2,400,400,.25)==100;
        assert VideoZoom.pan(2,400,400,-100)==-200;
        assert VideoZoom.pan(2,800,200,.3)==0;
        assert VideoZoom.pan(2,400,900,10)==700;
        assert VideoZoom.pan(2,400,400,Double.NaN)==0;
    }
}
