package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import java.util.Iterator;
import java.util.Set;

/** Bounded CSS-selector HTML extraction for QuickJS CatVod Spider modules. */
final class VodSpiderHtmlQuery {
    private static final int MAX_INPUT=2*1024*1024, MAX_PLAN=16*1024, MAX_OUTPUT=1024*1024;
    private static final int MAX_QUERIES=16, MAX_ROWS=1024, MAX_FIELDS=32;
    private static final Set<String> PLAN_KEYS=Set.of("queries");
    private static final Set<String> QUERY_KEYS=Set.of("selector","fields","maxRows");
    private static final Set<String> FIELD_KEYS=Set.of("selector","attribute","all");
    private VodSpiderHtmlQuery(){}

    static String query(String html,String planText)throws JSONException {
        if(html==null||html.length()>MAX_INPUT)throw new IllegalArgumentException("HTML input exceeds 2 MiB");
        if(planText==null||planText.length()>MAX_PLAN)throw new IllegalArgumentException("HTML query plan exceeds 16 KiB");
        JSONObject plan=new JSONObject(planText); keys(plan,PLAN_KEYS);
        JSONObject queries=plan.optJSONObject("queries");
        if(queries==null||queries.length()<1||queries.length()>MAX_QUERIES)throw new IllegalArgumentException("HTML query requires 1..16 queries");
        Element document=Jsoup.parse(html); JSONObject result=new JSONObject();
        for(Iterator<String> it=queries.keys();it.hasNext();){
            String name=it.next(); if(name.isEmpty()||name.length()>128)throw new IllegalArgumentException("Invalid HTML query name");
            JSONObject q=queries.getJSONObject(name); keys(q,QUERY_KEYS);
            String selector=requiredString(q,"selector");
            int maxRows=q.has("maxRows")?q.getInt("maxRows"):MAX_ROWS;
            if(maxRows<1||maxRows>MAX_ROWS)throw new IllegalArgumentException("maxRows must be 1..1024");
            JSONObject fields=q.optJSONObject("fields");
            if(fields==null||fields.length()<1||fields.length()>MAX_FIELDS)throw new IllegalArgumentException("HTML query requires 1..32 fields");
            JSONArray rows=new JSONArray(); int count=0;
            for(Element row:document.select(selector)){
                if(++count>maxRows)throw new IllegalArgumentException("HTML query exceeds maxRows: "+name);
                JSONObject values=new JSONObject();
                for(Iterator<String> fi=fields.keys();fi.hasNext();){
                    String fieldName=fi.next(); if(fieldName.isEmpty()||fieldName.length()>128)throw new IllegalArgumentException("Invalid HTML field name");
                    JSONObject field=fields.getJSONObject(fieldName); keys(field,FIELD_KEYS);
                    String childSelector=field.has("selector")?requiredString(field,"selector"):null;
                    String attribute=field.has("attribute")?requiredString(field,"attribute"):null;
                    boolean all=field.optBoolean("all",false);
                    if(field.has("all")&&!(field.opt("all") instanceof Boolean))throw new IllegalArgumentException("HTML field all must be boolean");
                    if(all){
                        JSONArray list=new JSONArray();
                        Iterable<Element> selected=childSelector==null?java.util.Collections.singletonList(row):row.select(childSelector);
                        for(Element el:selected){if(childSelector!=null&&el==row)continue;list.put(value(el,attribute));}
                        values.put(fieldName,list);
                    }else{
                        Element selected=childSelector==null?row:row.selectFirst(childSelector);
                        values.put(fieldName,selected==null?JSONObject.NULL:value(selected,attribute));
                    }
                }
                rows.put(values);
                if(rows.toString().length()>MAX_OUTPUT)throw new IllegalArgumentException("HTML query output exceeds 1 MiB");
            }
            result.put(name,rows);
        }
        String output=result.toString();
        if(output.length()>MAX_OUTPUT)throw new IllegalArgumentException("HTML query output exceeds 1 MiB");
        return output;
    }
    private static Object value(Element element,String attribute){
        if(attribute!=null)return element.hasAttr(attribute)?element.attr(attribute):JSONObject.NULL;
        return element.text();
    }
    private static String requiredString(JSONObject object,String key)throws JSONException{
        Object value=object.opt(key);
        if(!(value instanceof String)||((String)value).trim().isEmpty())throw new IllegalArgumentException("HTML query "+key+" must be a non-empty string");
        return (String)value;
    }
    private static void keys(JSONObject object,Set<String> allowed){
        for(Iterator<String> it=object.keys();it.hasNext();){String key=it.next();if(!allowed.contains(key))throw new IllegalArgumentException("Unknown HTML query option: "+key);}
    }
}
