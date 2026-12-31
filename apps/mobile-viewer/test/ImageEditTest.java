package de.eaglemobile.viewer;

public final class ImageEditTest {
    private static void reject(Runnable invalid){
        try{invalid.run();throw new AssertionError("Accepted invalid geometry");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args){
        ImageEdit portrait=new ImageEdit(240,150,6);
        for(int anchor=0;anchor<=2;anchor++){
            int[] m=portrait.margins(4,5,anchor);
            assert m[0]==1&&m[2]==1&&m[1]==55*anchor/2&&m[3]==55-m[1];
            portrait.crop(m[0],m[1],150-m[2],240-m[3]);
            assert portrait.width()==148&&portrait.height()==185;
        }
        portrait.rotate();
        assert portrait.width()==185&&portrait.height()==148;
        assert java.util.Arrays.equals(portrait.margins(1,1,2),new int[]{90,0,0,0});
        reject(()->portrait.margins(1,0,0));
        reject(()->portrait.margins(9,16,3));
        reject(()->new ImageEdit(8,10,1).margins(9,16,1));
        reject(()->portrait.crop(0,0,241,150));
        assert portrait.width()==185&&portrait.height()==148;
        // For each EXIF value, map raw upper left, upper right and lower left
        // to oriented corners (clockwise, starting at upper left).
        int[][] expected={{0,1,3},{1,0,2},{2,3,1},{3,2,0},{0,3,1},{1,2,0},{2,1,3},{3,0,2}};
        for(int exif=1;exif<=8;exif++){
            ImageEdit edit=new ImageEdit(240,150,exif);
            assert edit.width()==(exif<=4?240:150);
            assert edit.height()==(exif<=4?150:240);
            for(int i=0;i<3;i++)assert edit.corner(i)==expected[exif-1][i];
            edit.rotate();edit.rotate();edit.rotate();edit.rotate();edit.mirror();edit.mirror();
            for(int i=0;i<3;i++)assert edit.corner(i)==expected[exif-1][i];
        }
        ImageEdit e=new ImageEdit(240,150,1);
        reject(()->e.crop(0,0,0,80));
        reject(()->e.crop(-1,0,100,80));
        reject(()->e.crop(0,0,241,150));
        e.crop(20,30,220,130);
        assert e.width()==200&&e.height()==100;
        assert e.outputWidth(128)==128&&e.outputHeight(128)==64;
        e.rotate();
        assert e.width()==100&&e.height()==200&&e.left==20&&e.top==20;
        ImageEdit.Jpeg j=e.jpeg("128","83");
        assert j.width==64&&j.height==128&&j.quality==83;
        assert e.jpeg("1","1").width==1&&e.jpeg("200","100").height==200;
        reject(()->e.jpeg("201","90"));
        reject(()->e.jpeg("0","90"));
        reject(()->e.jpeg("200","101"));
        reject(()->e.jpeg("128","0"));
        reject(()->e.jpeg("","90"));
        reject(()->e.jpeg("200","2.5"));
        assert e.width()==100&&e.height()==200;
        e.mirror();
        assert e.left==30&&e.top==20&&e.right==130;
        assert e.outputWidth(2048)==100&&e.outputHeight(2048)==200;
        ImageEdit thin=new ImageEdit(3000,1,1);
        reject(()->thin.jpeg("2049","1"));
        assert thin.outputWidth(2048)==2048&&thin.outputHeight(2048)==1;
        assert ImageEdit.sample(720,960)==1;
        assert ImageEdit.sample(4000,3000)==2;
        assert ImageEdit.sample(6000,6000)==4;
        reject(()->ImageEdit.sample(Integer.MAX_VALUE,Integer.MAX_VALUE));
        reject(()->ImageEdit.sample(0,800));
        reject(()->e.outputWidth(4096));
    }
}
