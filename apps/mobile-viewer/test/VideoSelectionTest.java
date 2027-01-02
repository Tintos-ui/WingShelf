package de.eaglemobile.viewer;

public final class VideoSelectionTest {
    static void invalid(Runnable r){
        try{r.run();throw new AssertionError("Invalid input accepted");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        for(int duration:new int[]{1,999,2000,2001,59999,Integer.MAX_VALUE}){
            for(int at:new int[]{0,duration/2,duration-1}){
                VideoSelection view=VideoSelection.window(duration,at,true);
                assert view.end-view.start==Math.min(duration,2000);
                assert view.start<=at&&at<view.end;
                assert VideoSelection.window(duration,at,false).end==duration;
            }
        }
        assert VideoSelection.window(60000,25000,true).start==24000;
        invalid(()->VideoSelection.window(5000,5000,true));
        java.nio.file.Path base=java.nio.file.Files.createTempDirectory("marker-test");
        try{
            String name="CLIP-"+new String(new char[64]).replace('\0','a')+".bin";
            VideoSelection.Markers markers=new VideoSelection.Markers(base.toFile(),name,34000);
            markers.add("Opening",1000,1000);
            markers.add("Scene",2000,3000);
            VideoSelection.Markers reopened=new VideoSelection.Markers(base.toFile(),name,34000);
            assert reopened.list().size()==2;
            assert reopened.list().get(0).start==1000;
            assert reopened.list().get(1).end==3000;
            assert new VideoSelection.Markers(base.resolve("other").toFile(),name,34000).list().isEmpty();
            assert new VideoSelection.Markers(base.toFile(),name.replace('a','b'),34000).list().isEmpty();
            reopened.remove(reopened.list().get(0));
            assert markers.list().size()==1;
            assert markers.list().get(0).name.equals("Scene");
            try{markers.add("Wrong",9000,2000);throw new AssertionError();}catch(IllegalArgumentException expected){}
            try{markers.add("Wrong",34000,34000);throw new AssertionError();}catch(IllegalArgumentException expected){}
            try{markers.add("  ",0,0);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }finally{
            try(java.util.stream.Stream<java.nio.file.Path> files=java.nio.file.Files.walk(base)){
                files.sorted(java.util.Comparator.reverseOrder()).forEach(path->path.toFile().delete());
            }
        }
        assert VideoSelection.parse("1,025",1200)==1025;
        assert VideoSelection.parse("0",1200)==0;
        invalid(()->VideoSelection.parse("1e3",2000000));
        invalid(()->VideoSelection.parse("1.0011",2000));
        invalid(()->VideoSelection.parse("1.201",1200));
        invalid(()->VideoSelection.parse("-1",1200));
        assert VideoSelection.step(5,-100,3000)==0;
        assert VideoSelection.step(Integer.MAX_VALUE-1,100,Integer.MAX_VALUE)==Integer.MAX_VALUE-1;
        VideoSelection range=new VideoSelection(34000,21000,34000);
        assert range.sample(0,6)==21000;
        assert range.sample(5,6)==33999;
        invalid(()->range.sample(6,6));
        invalid(()->new VideoSelection(1000,500,500));
        invalid(()->new VideoSelection(1000,100,1001));
        VideoSelection large=new VideoSelection(Integer.MAX_VALUE,0,Integer.MAX_VALUE);
        assert large.sample(3,7)==1073741823;
        assert large.canTrim();
        assert !new VideoSelection(100,0,99).canTrim();
        assert new VideoSelection(100,0,100).canTrim();
        for(int ms:new int[]{119999,120000,120001,300000,600000}){
            VideoSelection full=new VideoSelection(ms,0,ms);
            assert full.canTrim()&&!full.canGif();
        }
        for(int ms:new int[]{300000,600000}){
            VideoSelection cut=new VideoSelection(ms,5200,ms-7000);
            assert cut.canTrim()&&!cut.canGif();
            assert cut.trimTimeUs(6000000,6000000)==0;
            assert cut.trimTimeUs(6000000,5999999)==-1;
            assert cut.trimTimeUs(6000000,cut.end*1000L-1)==cut.end*1000L-6000001;
            assert cut.trimTimeUs(6000000,cut.end*1000L)==-1;
        }
        assert range.canTrim();
        assert range.canGif();
        assert new VideoSelection(60000,0,60000).canGif();
        assert !new VideoSelection(60001,0,60001).canGif();
        assert range.withEdge(true,34000).start==33900;
        assert range.withEdge(false,0).end==21100;
        assert new VideoSelection(50,0,50).withEdge(true,49).start==0;
        assert new VideoSelection(34000,22000,34000).canGif();
        assert !new VideoSelection(80,0,80).canGif();
        assert range.trimTimeUs(22500000,23100000)==600000;
        assert range.trimTimeUs(22500000,22000000)==-1;
        assert range.trimTimeUs(22500000,34000000)==-1;
        invalid(()->range.trimTimeUs(20000000,23100000));
        invalid(()->range.trimTimeUs(34000000,34000000));
    }
}
