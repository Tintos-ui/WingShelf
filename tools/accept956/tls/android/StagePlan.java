package de.wingshelf.neutralcheck;

import java.util.*;
import java.util.function.LongSupplier;
import org.json.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static de.wingshelf.neutralcheck.NeutralApproval.check;

/** D2-S1 accepts one exact, pre-reviewed operation at a time. No network or model execution. */
final class StagePlan implements AutoCloseable {
    private final String peer;
    private final LongSupplier clock;
    private final String[] approved=new String[15];
    private final Set<String> seen=new HashSet<>();
    private String scope,request,cancel,revoke;
    private Object epoch;
    private int step;
    private boolean closed,running,cancelled;
    private long deadline;
    private static String wire(Object o)throws Exception{return NeutralApproval.encode(o,0);}
    private static String id(int n){return String.format(Locale.ROOT,"%064x",n);}
    private static String hex(Object value)throws Exception{
        check(value instanceof String&&((String)value).matches("[0-9a-f]{64}"));return (String)value;
    }
    StagePlan(JSONObject first,String peer,List<byte[]> frames,JSONArray local,LongSupplier clock,long start)throws Exception{
        this.peer=hex(peer);this.clock=clock;
        check(frames.size()==3&&local.length()==7);
        JSONArray plan=new JSONArray(wire(local));
        int frame=0;
        for(int i=0;i<15;i++){
            JSONObject b;
            if(i<7)b=plan.getJSONObject(i);
            else{
                b=new JSONObject().put("v",2).put("op",i==14?"revoke":"cancel");
                if(i<14)b.put("target",id(i-7));
                plan.put(b);
            }
            if(i==2||i==3){
                JSONArray list=new JSONArray();
                for(int n=0;n<i-1;n++){
                    byte[] jpeg=frames.get(frame++);check(jpeg.length<=240000);
                    list.put(Base64.getEncoder().encodeToString(jpeg));
                }
                b.put("images",list);
            }
            b.put("scope",id(0).replace('0','1')).put("id",id(i)).put("epoch",1);
            approved[i]=wire(b);
        }
        check(NeutralApproval.PINNED_TEMPLATE.equals(NeutralApproval.sha(wire(plan).getBytes(US_ASCII))));
        offer(first,0,start);
    }
    private String validate(JSONObject row,int i,String target)throws Exception{
        String body=wire(row),fresh=hex(row.get("id"));
        if(scope==null){
            scope=hex(row.get("scope"));epoch=row.get("epoch");
            check(!scope.equals(id(0).replace('0','1'))&&(epoch instanceof Long||epoch instanceof Integer)
                &&row.getLong("epoch")>=0&&row.getLong("epoch")<(1L<<52));
        }
        check(seen.add(fresh)&&!fresh.matches("0{63}[0-9a-e]")&&scope.equals(row.get("scope"))&&epoch.equals(row.get("epoch")));
        JSONObject test=new JSONObject(body);
        if(target!=null){check(target.equals(row.get("target")));test.put("target",id(i-7));}
        test.put("scope",id(0).replace('0','1')).put("id",id(i)).put("epoch",1);
        check(approved[i].equals(wire(test)));
        return body;
    }
    private void offer(JSONObject m,int i,long start)throws Exception{
        check(i<=7&&m.length()==(i<7?9:7)&&Integer.valueOf(3).equals(m.get("v"))
            &&(i<7?"offer":"finished").equals(m.get("op"))&&Integer.valueOf(i).equals(m.get("step"))
            &&peer.equals(m.get("peer"))&&Integer.valueOf(300000).equals(m.get("waitMs"))
            &&Integer.valueOf(120000).equals(m.get("runMs")));
        JSONObject r=m.getJSONObject("revoke");
        if(revoke==null)revoke=validate(r,14,null);else check(revoke.equals(wire(r)));
        if(i<7){
            JSONObject q=m.getJSONObject("request");
            request=validate(q,i,null);
            cancel=validate(m.getJSONObject("cancel"),i+7,hex(q.get("id")));
        }else request=cancel=null;
        step=i;deadline=start+300000;running=false;
    }
    private void active()throws Exception{check(!closed&&clock.getAsLong()<deadline);}
    synchronized byte[] confirmed(int i)throws Exception{
        active();check(i==step&&i<7&&!running&&!cancelled);
        running=true;deadline=clock.getAsLong()+120000;
        return request.getBytes(US_ASCII);
    }
    synchronized JSONObject result(int i,JSONObject msg,JSONObject pins,long received)throws Exception{
        active();check(i==step&&running&&!cancelled&&msg.length()==4&&Integer.valueOf(3).equals(msg.get("v"))
            &&"result".equals(msg.get("op")));
        JSONObject req=new JSONObject(request),reply=msg.getJSONObject("reply");
        ReviewedWire.bind(req,reply);StrictReply.checkResult(req,reply,pins);
        offer(msg.getJSONObject("next"),step+1,received);
        return reply;
    }
    synchronized byte[] cancel()throws Exception{
        active();check(running&&!cancelled);cancelled=true;return cancel.getBytes(US_ASCII);
    }
    synchronized byte[] revoke()throws Exception{
        active();try{return revoke.getBytes(US_ASCII);}finally{close();}
    }
    public synchronized void close(){closed=true;request=cancel=revoke=null;seen.clear();Arrays.fill(approved,null);}
}
