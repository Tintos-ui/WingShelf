package de.eaglemobile.viewer;

/** Independently constrain untrusted viewer coordinates to the fitted texture. */
final class VideoZoom {
    static float scale(double requested){
        return Double.isFinite(requested)?(float)Math.max(1,Math.min(5,requested)):1;
    }
    static float pan(float scale,int viewport,int fitted,double fraction){
        if(scale<=1||!Double.isFinite(fraction))return 0;
        float limit=Math.max(0,(fitted*scale-viewport)/2);
        return (float)Math.max(-limit,Math.min(limit,fraction*viewport));
    }
}
