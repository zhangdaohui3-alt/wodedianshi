package com.wodedianshi.tv;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
/** Bounded GitHub discovery with explainable freshness and ecosystem quality ranking. */
public final class SourceDiscoveryGitHubSearchPolicy {
 private static final int MAX_RESULTS_PER_QUERY=25, MAX_CANDIDATES=180;
 public static final class Candidate {
  public final String owner,repository,defaultBranch,language,description;
  public final int qualityScore,stars,forks;
  public final long pushedAt;
  Candidate(String o,String r,String b,int q,int s,int f,long p,String l,String d){owner=o;repository=r;defaultBranch=b;qualityScore=q;stars=s;forks=f;pushedAt=p;language=l;description=d;}
  public String repositoryUrl(){return "https://github.com/"+owner+"/"+repository;}
 }
 public static final class Batch {
  public final List<Candidate> candidates; public final String nextCursor;
  private Batch(List<Candidate> c,String n){candidates=Collections.unmodifiableList(new ArrayList<>(c));nextCursor=n==null?"":n;}
 }
 private SourceDiscoveryGitHubSearchPolicy(){}
 public static List<String> searchUrls(){
  ArrayList<String> u=new ArrayList<>();
  // Keep request count bounded for GitHub's unauthenticated search quota while
  // covering repository names, Chinese source terminology and common protocol ecosystems.
  for(String q:new String[]{"TVBox config","CatVod CMS","MacCMS 资源站","影视源 采集站",
          "影视接口 CMS JSON","IPTV M3U playlist","vod source T4 API"})u.add(searchUrl(q));
  return u;
 }
 private static String searchUrl(String q){try{return "https://api.github.com/search/repositories?q="+URLEncoder.encode(q,StandardCharsets.UTF_8.name())+"&sort=updated&order=desc&per_page="+MAX_RESULTS_PER_QUERY;}catch(Exception e){throw new IllegalStateException(e);}}
 public static List<Candidate> parseSearchResults(String json){
  LinkedHashMap<String,Candidate> unique=new LinkedHashMap<>(); if(json==null||json.trim().isEmpty())return new ArrayList<>();
  try{
   JSONArray items=new JSONObject(json).optJSONArray("items");if(items==null)return new ArrayList<>();
   for(int i=0;i<items.length()&&unique.size()<MAX_CANDIDATES;i++){
    JSONObject x=items.optJSONObject(i);if(x==null||x.optBoolean("archived",false)||x.optBoolean("disabled",false))continue;
    String[] p=x.optString("full_name","").trim().split("/",-1);if(p.length!=2||!safe(p[0])||!safe(p[1]))continue;
    String branch=x.optString("default_branch","main").trim();if(!isSafeBranch(branch))branch="main";
    int stars=Math.max(0,x.optInt("stargazers_count",0)),forks=Math.max(0,x.optInt("forks_count",0));
    long pushed=parseDate(x.optString("pushed_at",""));String lang=x.optString("language","").trim(),desc=x.optString("description","").trim();
    Candidate c=new Candidate(p[0],p[1],branch,qualityScore(stars,forks,pushed,lang,desc+" "+x.optString("name","")),stars,forks,pushed,lang,desc);
    String key=(p[0]+"/"+p[1]).toLowerCase(Locale.ROOT);Candidate old=unique.get(key);if(old==null||c.qualityScore>old.qualityScore)unique.put(key,c);
   }
  }catch(Exception e){return new ArrayList<>();}
  ArrayList<Candidate> ranked=new ArrayList<>(unique.values());
  ranked.sort(Comparator.comparingInt((Candidate c)->c.qualityScore).reversed().thenComparing(Comparator.comparingLong((Candidate c)->c.pushedAt).reversed()).thenComparing(c->c.repositoryUrl().toLowerCase(Locale.ROOT)));
  return ranked;
 }
 static int qualityScore(int stars,int forks,long pushed,String language,String description){
  int s=stars>=5000?30:stars>=1000?25:stars>=300?20:stars>=100?15:stars>=20?9:stars>0?4:0;
  s+=forks>=500?10:forks>=100?8:forks>=20?5:forks>0?2:0;
  long age=pushed<=0?Long.MAX_VALUE:Math.max(0,(System.currentTimeMillis()-pushed)/86400000L);
  s+=age<=30?30:age<=90?24:age<=180?17:age<=365?10:age<=730?4:0;
  String l=language==null?"":language.toLowerCase(Locale.ROOT);
  if(Arrays.asList("java","kotlin","python","javascript","typescript").contains(l))s+=8;
  String d=description==null?"":description.toLowerCase(Locale.ROOT);
  for(String token:new String[]{"tvbox","catvod","iptv","m3u","macms","vod","cms","video"})if(d.contains(token)){s+=12;break;}
  if(d.length()>=40)s+=3;return Math.min(100,s);
 }
 private static long parseDate(String value){try{SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));Date d=f.parse(value);return d==null?0:d.getTime();}catch(Exception e){return 0;}}
 public static Batch selectBatch(List<Candidate> cs,String after,int limit){
  if(cs==null||cs.isEmpty()||limit<=0)return new Batch(Collections.emptyList(),after);
  int start=0;if(after!=null&&!after.trim().isEmpty())for(int i=0;i<cs.size();i++)if(cs.get(i)!=null&&cs.get(i).repositoryUrl().equalsIgnoreCase(after.trim())){start=(i+1)%cs.size();break;}
  ArrayList<Candidate> out=new ArrayList<>();for(int i=0;i<Math.min(limit,cs.size());i++){Candidate c=cs.get((start+i)%cs.size());if(c!=null)out.add(c);}
  return new Batch(out,out.isEmpty()?after:out.get(out.size()-1).repositoryUrl());
 }
 public static boolean isSafeBranch(String v){if(v==null||v.trim().isEmpty()||v.length()>200)return false;String[] a=v.split("/",-1);if(a.length>8)return false;for(String x:a)if(!safe(x))return false;return true;}
 private static boolean safe(String v){return v!=null&&v.matches("[A-Za-z0-9_.-]{1,100}")&&!v.equals(".")&&!v.equals("..");}
}