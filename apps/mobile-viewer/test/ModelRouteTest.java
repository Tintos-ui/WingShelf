package de.eaglemobile.viewer;
import org.json.*;
import static de.eaglemobile.viewer.ModelRoute.Role.*;
public final class ModelRouteTest {
    interface Check { void run()throws Exception; }
    static void deny(Check action)throws Exception{
        try{action.run();throw new AssertionError("unexpected grant");}
        catch(java.io.IOException|IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        String digest="a".repeat(64),changed="b".repeat(64);
        JSONObject offer=new JSONObject().put("name","sample:one").put("digest",digest);
        ModelRoute route=new ModelRoute(new JSONArray().put(offer));
        deny(()->route.selected(VISION));
        for(ModelRoute.Role role:new ModelRoute.Role[]{CHAT,WRITING,TEXT_EMBEDDING})deny(()->route.select(role,offer));
        deny(()->new ModelRoute(new JSONArray().put(offer).put(offer)));
        deny(()->route.select(VISION,new JSONObject(offer.toString()).put("tool","web")));
        deny(()->route.select(VISION,new JSONObject(offer.toString()).put("name","another")));
        deny(()->route.select(VISION,new JSONObject(offer.toString()).put("digest",changed)));
        JSONObject load=route.select(VISION,offer);
        offer.put("digest",changed);load.put("name","substitution");
        JSONObject selected=route.selected(VISION);
        if(selected.length()!=2||!"sample:one".equals(selected.getString("name"))||
                !digest.equals(selected.getString("digest")))throw new AssertionError();
        deny(()->route.selected(CHAT));
        deny(()->route.select(VISION,selected));
        deny(()->new ModelRoute(new JSONArray()).select(VISION,selected));
    }
}
