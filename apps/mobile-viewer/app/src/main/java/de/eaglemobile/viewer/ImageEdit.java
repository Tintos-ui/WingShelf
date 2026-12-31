package de.eaglemobile.viewer;

/** Crop in oriented working pixels. Transform the crop along with the image. */
final class ImageEdit {
    // Destination corner for source top-left, top-right, bottom-left.
    private static final int[][] ORIENTATIONS={
        {0,1,3},{1,0,2},{2,3,1},{3,2,0},{0,3,1},{1,2,0},{2,1,3},{3,0,2}
    };
    private final int[] corners;
    int fullWidth,fullHeight,left,top,right,bottom;

    static int sample(int w,int h){
        if(w<1||h<1||w>65535||h>65535||(long)w*h>150000000L)throw new IllegalArgumentException();
        int sample=1;
        while(w>3072||h>3072||(long)w*h>6000000L){
            sample*=2;w=(w+1)/2;h=(h+1)/2;
        }
        return sample;
    }
    ImageEdit(int w,int h,int orientation){
        if(orientation<1||orientation>8)orientation=1;
        corners=ORIENTATIONS[orientation-1].clone();
        fullWidth=orientation>=5?h:w;fullHeight=orientation>=5?w:h;
        crop(0,0,fullWidth,fullHeight);
    }
    int corner(int index){return corners[index];}
    int width(){return right-left;}
    int height(){return bottom-top;}
    void crop(int x,int y,int r,int b){
        if(x<0||y<0||x>=r||y>=b||r>fullWidth||b>fullHeight)throw new IllegalArgumentException();
        left=x;top=y;right=r;bottom=b;
    }
    // Largest whole ratio in the full oriented source, independent of previous trims.
    int[] margins(int x,int y,int anchor){
        if(x<=0||y<=0||anchor<0||anchor>2)throw new IllegalArgumentException();
        int units=Math.min(fullWidth/x,fullHeight/y);
        if(units==0)throw new IllegalArgumentException();
        int dx=fullWidth-units*x,dy=fullHeight-units*y;
        // Center integer rounding slack on the shorter axis.
        int l=dx>=x?dx*anchor/2:dx/2,t=dy>=y?dy*anchor/2:dy/2;
        return new int[]{l,t,dx-l,dy-t};
    }
    void rotate(){
        for(int i=0;i<3;i++)corners[i]=(corners[i]+1)%4;
        int w=fullWidth;fullWidth=fullHeight;fullHeight=w;
        crop(fullWidth-bottom,left,fullWidth-top,right);
    }
    void mirror(){
        for(int i=0;i<3;i++)corners[i]^=1;
        crop(fullWidth-right,top,fullWidth-left,bottom);
    }
    private int scaled(int value,int cap){
        if(cap<=0||cap>2048)throw new IllegalArgumentException();
        return Math.max(1,Math.round(value*Math.min(1f,cap/(float)Math.max(width(),height()))));
    }
    int outputWidth(int cap){return scaled(width(),cap);}
    int outputHeight(int cap){return scaled(height(),cap);}

    static final class Jpeg {
        final int width,height,quality;
        Jpeg(int w,int h,int q){width=w;height=h;quality=q;}
    }
    int maxEdge(){return Math.min(2048,Math.max(width(),height()));}
    Jpeg jpeg(String edge,String quality){
        if(!edge.matches("[0-9]{1,4}")||!quality.matches("[0-9]{1,3}"))
            throw new IllegalArgumentException();
        int n=Integer.parseInt(edge),q=Integer.parseInt(quality);
        if(n<1||n>maxEdge()||q<1||q>100)throw new IllegalArgumentException();
        return new Jpeg(outputWidth(n),outputHeight(n),q);
    }
}
