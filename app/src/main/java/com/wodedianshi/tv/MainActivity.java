package com.wodedianshi.tv;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.video.VideoFrameMetadataListener;
import androidx.media3.exoplayer.analytics.AnalyticsListener;
import androidx.media3.exoplayer.source.LoadEventInfo;
import androidx.media3.exoplayer.source.MediaLoadData;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;
import java.io.*;
import org.json.JSONArray;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import androidx.work.WorkManager;
import androidx.work.PeriodicWorkRequest;
import androidx.work.Constraints;
import androidx.work.NetworkType;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.ExistingWorkPolicy;
import androidx.work.Data;
import androidx.work.WorkInfo;
import java.util.concurrent.TimeUnit;

@UnstableApi
public class MainActivity extends Activity {
  private ExoPlayer player;
  private boolean activityStarted=false;
  private boolean decoderInventoryRecorded=false;
  private PlayerView video;
  private LinearLayout rootLayout, categoryPane, channelPane, mainPane;
  private ScrollView channelScroll;
  private TextView playbackInfo;
  private boolean fullScreenPlayback = false;
  private boolean fullscreenRemoteDialogOpen = false;
  private PopupWindow fullscreenMenuPopup;
  private TextView fullscreenMenuButton;
  private TextView fullscreenSourceButton;
  private TextView fullscreenFavoriteButton;
  private LinearLayout categoryMenuItems;
  private Button fullscreenAspectMenuItem;
  private Runnable hideFullscreenControls;
  private boolean fullscreenControlsVisible=false;
  private TextView channelZapOverlay;
  private TextView channelNameOverlay;
  private TextView networkSpeedOverlay;
  private Runnable networkSpeedUpdater;
  private Runnable hideChannelZapOverlay;
  private boolean manualSourceSwitch = false;
  private volatile boolean startupDataReady=false;
  private LinearLayout list;
  private TextView info;
  private EditText search;
  private int livePageIndex=0;
  private Button livePreviousPageButton,liveNextPageButton;
  private TextView livePageStatus;
  private final ArrayList<Channel> channels = new ArrayList<>();
  // Keep country/state/city playlists scoped to the destination currently selected.
  private volatile Set<String> activeGeoChannelKeys=null;
  // Dedicated local-area filter; keep the sidebar category as 地方 so a label
  // such as “全部河北频道” can never fall through to the global category.
  private boolean localRegionFilterActive=false;
  private String activeLocalProvince=null;
  private String activeLocalCity=null;
  private Set<String> parsingGeoChannelKeys=null;
  private final HashSet<String> favorites = new HashSet<>();
  private final ArrayList<Button> menuButtons = new ArrayList<>();
  // Fast indexes prevent quadratic duplicate scans as channel lists grow.
  private final HashMap<String,Channel> channelsByUrl = new HashMap<>();
  private final HashMap<String,Channel> channelsByIdentity = new HashMap<>();
  private final ExecutorService worker = Executors.newSingleThreadExecutor();
  // Bound queued thumbnail work: fast scrolling must not build an unbounded
  // network/decode backlog on Android TV. Rejected cards use the local fallback poster.
  private final ExecutorService posterWorker = new ThreadPoolExecutor(
      2,2,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(48),
      new ThreadPoolExecutor.AbortPolicy());
  // Bounded executor for live playlist fetches; this pool is shared by channel discovery only.
  private final ExecutorService playlistFetchWorker = Executors.newFixedThreadPool(4);
  private final Handler uiHandler = new Handler(Looper.getMainLooper());
  private Runnable pendingSearchRefresh;
  private boolean favoriteMode = false;
  private int selected = -1;
  // Local parental controls: elapsed-time accounting is monotonic and only runs while the app is foregrounded.
  private long playbackGeneration = 0;
  private String currentMediaId = "";
  // Video-frame metadata callbacks run on the playback thread. Gate one UI handoff
  // per source so no ExoPlayer getter is ever called from that callback thread.
  private static class Channel {
    String name, url, group;
    ArrayList<String> backups = new ArrayList<>();
    int activeSource = 0;
    Channel(String n,String u,String g){name=n;url=u;group=g;backups.add(u);}
    String key(){return name+"|"+url;}
  }
  public void onCreate(Bundle b) {
    super.onCreate(b);
    setSourceUpdatePlaybackActive(false); // Clear stale state if Android previously killed the process.
    // Render the shell immediately. Parsing a large saved playlist and rebuilding
    // channel indexes can be expensive on older TV boxes, so do it off the UI thread.
    makeUi();
    worker.execute(()->{
      long restoreStarted=android.os.SystemClock.elapsedRealtime();
      restore();
      long restoreElapsed=android.os.SystemClock.elapsedRealtime()-restoreStarted;
      runOnUiThread(()->{
        if(isFinishing())return;
        startupDataReady=true;
        if(search!=null)search.setEnabled(true);
        if(categoryMenuItems!=null)for(int i=0;i<categoryMenuItems.getChildCount();i++)categoryMenuItems.getChildAt(i).setEnabled(true);
        refresh();
        if(info!=null)info.setText(channels.isEmpty()?"频道列表已就绪，请选择栏目或导入频道源":"已载入 "+channels.size()+" 个频道 · 选择频道开始播放");
        // Keep auto-resume, but only after the restored catalogue is ready.
        uiHandler.postDelayed(()->{if(!isFinishing()&&selected<0)restoreLastChannel();},350L);
        android.util.Log.i("MyTVStartup","restore_ms="+restoreElapsed+" channels="+channels.size());
      });
    });
    uiHandler.postDelayed(()->{
      if(!isFinishing())worker.execute(()->{
        loadBundledHdBackups();
        runOnUiThread(()->{if(!isFinishing()){persist();refresh();}});
      });
    },900L);
    uiHandler.postDelayed(()->{if(!isFinishing())scheduleAutomaticSourceUpdates();},1600L);
  }
  // Apply newly bundled, explicitly identified 1080p sources once on upgrade,
  // including for users whose channel list was already saved by an older build.
  private void loadBundledHdBackups(){
    android.content.SharedPreferences prefs=getSharedPreferences("mytv",0);
    // The bundled playlist is an upgrade migration, not startup work. The old
    // implementation reparsed the entire M3U and resorted every channel on
    // every launch, making app entry progressively slower as the list grew.
    final int bundledVersion=3;
    if(prefs.getInt("bundled_channels_version",0)>=bundledVersion)return;
    boolean loaded=false;
    try(InputStream in=getAssets().open("default_channels.m3u")){
      parse(read(in));
      loaded=true;
    }catch(Exception ignored){}
    boolean changed=false;
    synchronized(channels){
      for(Channel c:channels){
        if(c.backups==null||c.backups.size()<2)continue;
        String active=(c.activeSource>=0&&c.activeSource<c.backups.size())?c.backups.get(c.activeSource):c.url;
        ArrayList<String> ordered=new ArrayList<>(c.backups);
        // Stable sort: known HD/bitrate sources first; unknown sources keep their relative order.
        ordered.sort((a,b)->Double.compare(observedSourceScore(b),observedSourceScore(a)));
        if(!ordered.equals(c.backups)){
          c.backups.clear();c.backups.addAll(ordered);
          int index=c.backups.indexOf(active);c.activeSource=index>=0?index:0;
          changed=true;
        }
      }
    }
    if(changed)persist();
    if(loaded)prefs.edit().putBoolean("source_quality_order_v2",true).putInt("bundled_channels_version",bundledVersion).apply();
  }
  private int sourceQualityScore(String source){
    return SourceQualityScorer.labelScore(source);
  }
  private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
  // Mouse hover and D-pad focus are independent states. Hover never steals or clears focus.
  private boolean isCurrentPlayingRow(View view){
    return view!=null&&view.getTag() instanceof Integer&&((Integer)view.getTag())==selected;
  }
  private void styleLiveChannelButton(Button b,int normalColor){
    b.setFocusable(true);b.setFocusableInTouchMode(true);
    b.setTextColor(Color.WHITE);
    applyLiveChannelRowStyle(b,normalColor);
    b.setOnFocusChangeListener((v,focused)->{
      saveLiveDiagnostic("CHANNEL_FOCUS",(b.getText()==null?"频道":b.getText().toString())+" focused="+focused);
      if(!b.isHovered())applyLiveChannelRowStyle(b,normalColor);
      b.setScaleX(focused?1.04f:1f);b.setScaleY(focused?1.04f:1f);
      b.setElevation(focused?dp(8):0);
    });
    b.setOnHoverListener((v,event)->{
      int action=event.getActionMasked();
      if(action==android.view.MotionEvent.ACTION_HOVER_ENTER||action==android.view.MotionEvent.ACTION_HOVER_MOVE){
        if(action==android.view.MotionEvent.ACTION_HOVER_ENTER)
          saveLiveDiagnostic("CHANNEL_HOVER",(b.getText()==null?"频道":b.getText().toString())+" focus="+b.hasFocus());
        GradientDrawable hover=new GradientDrawable();hover.setColor(Color.rgb(32,78,118));
        hover.setCornerRadius(dp(7));hover.setStroke(dp(2),Color.rgb(105,185,245));
        b.setBackground(hover);b.setScaleX(1.04f);b.setScaleY(1.04f);b.setElevation(dp(8));
      }else if(action==android.view.MotionEvent.ACTION_HOVER_EXIT){
        applyLiveChannelRowStyle(b,normalColor);
        boolean focused=b.hasFocus();
        b.setScaleX(focused?1.04f:1f);b.setScaleY(focused?1.04f:1f);b.setElevation(focused?dp(8):0);
      }
      return false;
    });
  }
  private void applyLiveChannelRowStyle(Button button,int normalColor){
    boolean playing=isCurrentPlayingRow(button),focused=button.hasFocus();
    int base=playing?Color.rgb(12,92,132):normalColor;
    GradientDrawable bg=makeButtonBg(base,focused);
    if(playing)bg.setStroke(dp(focused?3:2),Color.rgb(255,190,70));
    button.setBackground(bg);
    button.setTextColor(Color.WHITE);
    button.setSelected(playing);
    button.setActivated(playing);
  }
  private void updateLiveChannelPresentation(){
    if(list!=null){
      for(int i=0;i<list.getChildCount();i++){
        View child=list.getChildAt(i);
        if(!(child instanceof Button)||!(child.getTag() instanceof Integer))continue;
        int index=(Integer)child.getTag();
        if(index<0||index>=channels.size())continue;
        Channel channel=channels.get(index);
        String title=isCctvChannel(channel)?displayChannelName(channel.name):channel.name;
        String group=isCctvChannel(channel)?"":(channel.group.isEmpty()?"":" · "+channel.group);
        ((Button)child).setText((index==selected?"▶ ":"")+(favorites.contains(channel.key())?"★ ":"")+title+group);
        ((Button)child).setContentDescription(index==selected?"当前正在播放："+title:title);
        applyLiveChannelRowStyle((Button)child,Color.rgb(35,45,62));
      }
    }
    if(channelNameOverlay!=null){
      if(selected>=0&&selected<channels.size()){
        Channel channel=channels.get(selected);
        channelNameOverlay.setText("正在播放  ·  "+(isCctvChannel(channel)?displayChannelName(channel.name):channel.name));
        channelNameOverlay.setVisibility(fullScreenPlayback?View.VISIBLE:View.GONE);
      }else channelNameOverlay.setVisibility(View.GONE);
    }
  }
  private void styleTvButton(Button b,int normalColor){
    b.setFocusable(true);b.setFocusableInTouchMode(true);b.setTextColor(Color.WHITE);
    b.setBackground(makeButtonBg(normalColor,false));
    b.setOnFocusChangeListener((v,focused)->{
      saveLiveDiagnostic("UI_FOCUS",(b.getText()==null?"按钮":b.getText().toString())+" focused="+focused);
      if(!b.isHovered())b.setBackground(makeButtonBg(normalColor,focused));
      b.setScaleX(focused?1.025f:1f);b.setScaleY(focused?1.025f:1f);b.setElevation(focused?dp(6):0);
    });
    b.setOnHoverListener((v,event)->{
      int action=event.getActionMasked();
      if(action==android.view.MotionEvent.ACTION_HOVER_ENTER||action==android.view.MotionEvent.ACTION_HOVER_MOVE){
        if(action==android.view.MotionEvent.ACTION_HOVER_ENTER)
          saveLiveDiagnostic("UI_HOVER",(b.getText()==null?"按钮":b.getText().toString())+" focus="+b.hasFocus());
        GradientDrawable hover=new GradientDrawable();hover.setColor(Color.rgb(35,91,139));
        hover.setCornerRadius(dp(7));hover.setStroke(dp(2),Color.rgb(105,185,245));
        b.setBackground(hover);b.setScaleX(1.025f);b.setScaleY(1.025f);b.setElevation(dp(6));
      }else if(action==android.view.MotionEvent.ACTION_HOVER_EXIT){
        boolean focused=b.hasFocus();b.setBackground(makeButtonBg(normalColor,focused));
        b.setScaleX(focused?1.025f:1f);b.setScaleY(focused?1.025f:1f);b.setElevation(focused?dp(6):0);
      }
      return false;
    });
  }
  private GradientDrawable makeButtonBg(int color,boolean focused){
    GradientDrawable d=new GradientDrawable(); d.setColor(focused?Color.rgb(22,105,185):color);
    d.setCornerRadius(dp(7));
    d.setStroke(dp(focused?3:1),focused?Color.rgb(80,190,255):Color.rgb(76,91,112));
    return d;
  }
  // Keep live TV and VOD on the same decoder policy. Hardware decoders remain preferred;
  // Media3 falls back to another available system decoder only when the selected decoder fails.
  private boolean isDecoderFallbackEnabled(){
    return getSharedPreferences("mytv",0).getInt("decoder_mode",0)==1;
  }
  private void restore(){
    android.content.SharedPreferences p=getSharedPreferences("mytv",0);
    favorites.addAll(p.getStringSet("fav",new HashSet<>()));
    try {
      org.json.JSONArray a=new org.json.JSONArray(p.getString("channels","[]"));
      for(int i=0;i<a.length();i++){org.json.JSONObject o=a.getJSONObject(i);Channel c=new Channel(o.getString("name"),o.getString("url"),o.optString("group","")); org.json.JSONArray src=o.optJSONArray("sources"); if(src!=null){c.backups.clear();for(int j=0;j<src.length();j++){String u=src.optString(j);if(u.startsWith("http://")||u.startsWith("https://"))c.backups.add(u);}if(c.backups.isEmpty())c.backups.add(c.url);}c.activeSource=Math.max(0,Math.min(o.optInt("activeSource",0),c.backups.size()-1));channels.add(c);}
    } catch(Exception ignored) {}
    rebuildChannelIndexes();
    if(!p.getBoolean("defaults_loaded",false)){
      if(channels.isEmpty()){
        try(InputStream in=getAssets().open("default_channels.m3u")){
          String bundled=read(in);
          parse(bundled);
          persist();
        } catch(Exception ignored) {}
      }
      p.edit().putBoolean("defaults_loaded",true).apply();
    }
  }
  private void rebuildChannelIndexes(){
    synchronized(channels){
      // Preserve display order while using a plain hash index for duplicate lookup.
      // This avoids allocating a LinkedHashMap entry for every restored channel.
      HashMap<String,Channel> firstByIdentity=new HashMap<>(Math.max(16,channels.size()*2));
      ArrayList<Channel> compact=new ArrayList<>(channels.size());
      for(Channel c:channels){
        if(c.backups==null)c.backups=new ArrayList<>();
        if(c.backups.isEmpty()&&c.url!=null&&!c.url.isEmpty())c.backups.add(c.url);
        String key=identity(c.name,c.group,c.url);
        Channel keep=firstByIdentity.get(key);
        if(keep==null){firstByIdentity.put(key,c);compact.add(c);}
        else{
          for(String source:c.backups)if(source!=null&&!source.isEmpty()&&!keep.backups.contains(source))keep.backups.add(source);
          if(favorites.contains(c.key()))favorites.add(keep.key());
        }
      }
      channels.clear();channels.addAll(compact);
      channelsByUrl.clear();channelsByIdentity.clear();
      for(Channel c:channels){
        for(String u:c.backups)channelsByUrl.put(u,c);
        channelsByIdentity.put(identity(c.name,c.group,c.url),c);
      }
    }
  }
  private String canonicalChannelName(String name){
    String value=name==null?"":name.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s_—–·•]","");
    java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?:CCTV|中央电视台|央视)[-]?(\\d{1,2}\\+?|NEWS|4K|8K)").matcher(value);
    if(m.find())return "CCTV-"+m.group(1);
    String[] chinese={"","一","二","三","四","五","六","七","八","九","十","十一","十二","十三","十四","十五","十六","十七"};
    for(int i=1;i<chinese.length;i++)if(value.matches(".*中央(?:电视台)?"+chinese[i]+"套.*"))return "CCTV-"+i;
    if(value.contains("中央电视台综合频道"))return "CCTV-1";
    if(value.contains("中央电视台财经频道"))return "CCTV-2";
    if(value.contains("中央电视台综艺频道"))return "CCTV-3";
    if(value.contains("中央电视台中文国际频道"))return "CCTV-4";
    if(value.contains("中央电视台体育频道"))return "CCTV-5";
    if(value.contains("中央电视台电影频道"))return "CCTV-6";
    // Strip quality/live suffixes before matching the same satellite channel across hosts.
    value=value.replace("超高清","").replace("高清","").replace("超清","").replace("1080P","").replace("720P","").replace("4K高清","").replace("HD","").replace("FHD","").replace("直播","").replace("频道直播","");
    if(value.endsWith("湖南台"))return "湖南卫视";
    if(value.endsWith("浙江台"))return "浙江卫视";
    if(value.endsWith("江苏台"))return "江苏卫视";
    if(value.endsWith("东方台"))return "东方卫视";
    if(value.endsWith("北京台"))return "北京卫视";
    if(value.endsWith("广东台"))return "广东卫视";
    return value;
  }
  private boolean isCctvChannel(Channel c){
    return canonicalChannelName(c==null?"":c.name).startsWith("CCTV-")
        ||(c!=null&&((c.name+" "+c.group).toUpperCase(Locale.ROOT).contains("CCTV")
        ||(c.name+" "+c.group).contains("央视")||(c.name+" "+c.group).contains("中央电视台")));
  }
  private int cctvSortOrder(Channel c){
    String key=canonicalChannelName(c==null?"":c.name);
    if(!key.startsWith("CCTV-"))key=canonicalChannelName(c==null?"":c.group);
    try{
      String n=key.substring(5);
      if(n.matches("\\d{1,2}\\+?"))return Integer.parseInt(n.replace("+",""));
      if(n.equals("NEWS"))return 90;
      if(n.equals("4K"))return 91;
      if(n.equals("8K"))return 92;
    }catch(Exception ignored){}
    return 999;
  }
  private String displayChannelName(String name){
    String key=canonicalChannelName(name);
    if(!key.startsWith("CCTV-"))return name==null?"":name;
    String suffix=key.substring(5);
    String[] titles={"","综合","财经","综艺","中文国际","体育","电影","国防军事","电视剧","纪录","科教","戏曲","社会与法","新闻","少儿","音乐","奥林匹克","农业农村"};
    try{
      if(suffix.matches("\\d{1,2}\\+?")){
        int n=Integer.parseInt(suffix.replace("+",""));
        if(n>=1&&n<titles.length)return "CCTV-"+n+" "+titles[n];
      }
    }catch(Exception ignored){}
    if(suffix.equals("NEWS"))return "CCTV-NEWS 新闻";
    if(suffix.equals("4K"))return "CCTV-4K 超高清";
    if(suffix.equals("8K"))return "CCTV-8K 超高清";
    return key;
  }
  private String identity(String name,String group){
    String canonical=canonicalChannelName(name);
    if(canonical.startsWith("CCTV-"))return canonical+"|cctv";
    return canonical.toLowerCase(Locale.ROOT)+"|"+(group==null?"":group.trim().toLowerCase(Locale.ROOT));
  }
  // Satellite channels have a stable canonical identity across different source hosts.
  // Generic/local names retain host separation to avoid merging unrelated "News" channels.
  private String identity(String name,String group,String url){
    String canonical=canonicalChannelName(name);
    if(canonical.startsWith("CCTV-"))return canonical+"|cctv";
    if(canonical.contains("卫视"))return canonical.toLowerCase(Locale.ROOT)+"|satellite";
    String base=canonical.toLowerCase(Locale.ROOT)+"|"+(group==null?"":group.trim().toLowerCase(Locale.ROOT));
    try{java.net.URI u=java.net.URI.create(url==null?"":url);String host=u.getHost();if(host!=null&&!host.isEmpty())return base+"|host:"+host.toLowerCase(Locale.ROOT);}
    catch(Exception ignored){}
    return base+"|url:"+(url==null?"":url.trim());
  }
  private void saveLastChannel(){
    if(selected<0||selected>=channels.size())return;
    Channel c=channels.get(selected);
    // Persist the channel, not the last attempted source. startCurrentSource() calls
    // this before playback succeeds, so last_source_url could permanently remember
    // a dead endpoint and make every next launch start from that failed URL.
    getSharedPreferences("mytv",0).edit()
        .putString("last_channel_identity",identity(c.name,c.group,c.url))
        .putString("last_channel_url",c.url).apply();
  }
  private void restoreLastChannel(){
    android.content.SharedPreferences p=getSharedPreferences("mytv",0);
    String savedIdentity=p.getString("last_channel_identity","");
    if(savedIdentity.isEmpty())return;
    String savedUrl=p.getString("last_channel_url","");
    int found=-1;
    for(int i=0;i<channels.size();i++){
      Channel c=channels.get(i);
      if(identity(c.name,c.group,c.url).equals(savedIdentity)
          &&(savedUrl.isEmpty()||c.url.equals(savedUrl))){found=i;break;}
    }
    if(found<0){
      for(int i=0;i<channels.size();i++){
        Channel c=channels.get(i);
        if(identity(c.name,c.group,c.url).equals(savedIdentity)){found=i;break;}
      }
    }
    // Older builds stored the pre-normalized identity; use the saved primary URL
    // as a migration fallback after duplicate channels have been consolidated.
    if(found<0&&!savedUrl.isEmpty()){
      for(int i=0;i<channels.size();i++){
        Channel c=channels.get(i);
        if(c.url.equals(savedUrl)||c.backups.contains(savedUrl)){found=i;break;}
      }
    }
    if(found<0)return;
    // Never resume a source merely because it was the last attempted one. It may
    // have timed out before the app closed. Start from the channel's primary source.
    channels.get(found).activeSource=0;
    play(found);
  }
  private void persist(){
    try {
      org.json.JSONArray a=new org.json.JSONArray();
      for(Channel c:channels){org.json.JSONObject o=new org.json.JSONObject();o.put("name",c.name);o.put("url",c.url);o.put("group",c.group);o.put("activeSource",c.activeSource);org.json.JSONArray src=new org.json.JSONArray();for(String u:c.backups)src.put(u);o.put("sources",src);a.put(o);}
      getSharedPreferences("mytv",0).edit().putString("channels",a.toString()).putStringSet("fav",new HashSet<>(favorites)).apply();
    } catch(Exception ignored) {}
  }
  private String activeCategory="全部";
  private void makeUi(){
    LinearLayout root=new LinearLayout(this);rootLayout=root;root.setOrientation(0);root.setPadding(dp(10),dp(8),dp(10),dp(8));root.setBackgroundColor(Color.rgb(8,13,24));
    LinearLayout cats=new LinearLayout(this);categoryPane=cats;cats.setOrientation(1);cats.setBackgroundColor(Color.rgb(16,24,40));
    TextView logo=new TextView(this);logo.setText("我的\\n电视");logo.setTextColor(Color.WHITE);logo.setTextSize(21);logo.setGravity(Gravity.CENTER);cats.addView(logo,new LinearLayout.LayoutParams(-1,dp(64)));
    // "中国" was an empty duplicate entry; China channels are already grouped by CCTV,
    // satellite and local areas. Keep one clear "地方" entry.
    String[] names={"收藏","央视","卫视","地方","港澳台","全部","全球频道","国家地区","娱乐频道","国际新闻","体育","天气","教育","自建频道"};
    LinearLayout catItems=new LinearLayout(this);categoryMenuItems=catItems;catItems.setOrientation(1);
    for(String name:names){Button x=new Button(this);x.setText(name);x.setTextColor(Color.WHITE);x.setTextSize(15);x.setMinHeight(dp(0));x.setMinimumHeight(0);x.setPadding(dp(4),0,dp(4),0);styleTvButton(x,name.equals(activeCategory)?Color.rgb(26,112,190):Color.rgb(16,24,40));x.setOnClickListener(v->{if(!startupDataReady){toast("正在恢复频道数据，请稍候");return;}activeGeoChannelKeys=null;localRegionFilterActive=false;activeLocalProvince=null;activeLocalCity=null;livePageIndex=0;activeCategory=name;favoriteMode=name.equals("收藏");if(name.equals("全球频道"))loadGlobalChannels();if(name.equals("国家地区"))showCountryDialog();if(name.equals("娱乐频道"))loadEntertainmentChannels();if(name.equals("港澳台"))loadRegionChannels();if(name.equals("央视")||name.equals("卫视")||name.equals("地方"))loadChinaChannels();if(name.equals("地方"))showProvinceDialog();for(int i=0;i<catItems.getChildCount();i++){View z=catItems.getChildAt(i);if(z instanceof Button)((Button)z).setBackground(makeButtonBg(((Button)z).getText().toString().equals(activeCategory)?Color.rgb(26,112,190):Color.rgb(16,24,40),z.hasFocus()));}refresh();focusFirstChannelInMenu();});catItems.addView(x,new LinearLayout.LayoutParams(-1,dp(43)));}
    ScrollView catScroll=new ScrollView(this);catScroll.setFillViewport(false);catScroll.addView(catItems);cats.addView(catScroll,new LinearLayout.LayoutParams(-1,0,1));
    Button settings=new Button(this);settings.setText("设置");settings.setTextColor(Color.WHITE);styleTvButton(settings,Color.rgb(35,45,62));settings.setOnClickListener(v->{if(!startupDataReady){toast("正在恢复频道数据，请稍候");return;}new AlertDialog.Builder(this).setTitle("设置与管理").setItems(new String[]{"导入 M3U 文件","导入播放列表网址","手动添加频道","导出 M3U 配置","直播频道分类","解码与声音设置","卡顿自动切换备用源","立即更新频道源","后台自动更新："+(getSharedPreferences("mytv",0).getBoolean("auto_source_update",true)?"开启":"关闭"),"查看更新状态","右下角显示网速："+(getSharedPreferences("mytv",0).getBoolean("show_network_speed",false)?"开启":"关闭") },(d,w)->{if(w==0)chooseFile();else if(w==1)urlDialog();else if(w==2)addDialog();else if(w==3)exportFile();else if(w==4)officialDialog();else if(w==5)decoderSettingsDialog();else if(w==6)bufferingSwitchSettingsDialog();else if(w==7)startManualSourceUpdate();else if(w==8)toggleAutomaticSourceUpdates();else if(w==9)showSourceUpdateStatus();else if(w==10)toggleNetworkSpeed();}).show();});cats.addView(settings,new LinearLayout.LayoutParams(-1,dp(48)));
    LinearLayout channelPane=new LinearLayout(this);this.channelPane=channelPane;channelPane.setOrientation(1);channelPane.setPadding(dp(8),0,dp(8),0);channelPane.setBackgroundColor(Color.rgb(19,29,47));
    TextView title=new TextView(this);title.setText("频道列表");title.setTextColor(Color.WHITE);title.setTextSize(19);title.setPadding(dp(8),dp(10),0,dp(8));channelPane.addView(title);
    search=new EditText(this);search.setSingleLine(true);search.setTextColor(Color.WHITE);search.setHintTextColor(Color.LTGRAY);search.setHint("搜索频道");search.setEnabled(false);channelPane.addView(search,new LinearLayout.LayoutParams(-1,dp(44)));
    LinearLayout livePaging=new LinearLayout(this);livePaging.setOrientation(0);livePaging.setGravity(Gravity.CENTER_VERTICAL);
    livePreviousPageButton=new Button(this);livePreviousPageButton.setText("上一页");livePreviousPageButton.setAllCaps(false);livePreviousPageButton.setTextSize(12);livePreviousPageButton.setMinHeight(0);livePreviousPageButton.setMinimumHeight(0);livePreviousPageButton.setPadding(dp(2),0,dp(2),0);styleTvButton(livePreviousPageButton,Color.rgb(35,55,78));
    livePageStatus=new TextView(this);livePageStatus.setTextColor(Color.LTGRAY);livePageStatus.setTextSize(11);livePageStatus.setGravity(Gravity.CENTER);livePageStatus.setText("第 1 页"); 
    liveNextPageButton=new Button(this);liveNextPageButton.setText("下一页");liveNextPageButton.setAllCaps(false);liveNextPageButton.setTextSize(12);liveNextPageButton.setMinHeight(0);liveNextPageButton.setMinimumHeight(0);liveNextPageButton.setPadding(dp(2),0,dp(2),0);styleTvButton(liveNextPageButton,Color.rgb(35,55,78));
    livePaging.addView(livePreviousPageButton,new LinearLayout.LayoutParams(0,dp(34),1));livePaging.addView(livePageStatus,new LinearLayout.LayoutParams(0,dp(34),1));livePaging.addView(liveNextPageButton,new LinearLayout.LayoutParams(0,dp(34),1));
    channelPane.addView(livePaging,new LinearLayout.LayoutParams(-1,dp(36)));
    livePreviousPageButton.setOnClickListener(v->{if(livePageIndex>0){livePageIndex--;refresh();channelScroll.post(()->channelScroll.scrollTo(0,0));}});
    liveNextPageButton.setOnClickListener(v->{int pages=Math.max(1,(getCurrentLiveMatchCount()+59)/60);if(livePageIndex+1<pages){livePageIndex++;refresh();channelScroll.post(()->channelScroll.scrollTo(0,0));}});

    list=new LinearLayout(this);list.setOrientation(1);channelScroll=new ScrollView(this);channelScroll.setFocusable(false);channelScroll.addView(list);channelPane.addView(channelScroll,new LinearLayout.LayoutParams(-1,0,1));
    LinearLayout main=new LinearLayout(this);mainPane=main;main.setOrientation(1);main.setPadding(dp(10),0,0,0);
    info=new TextView(this);playbackInfo=info;info.setText("欢迎使用我的电视\\n请从左侧选择栏目，或在设置中导入你有权使用的直播源。");info.setTextColor(Color.WHITE);info.setTextSize(16);info.setPadding(dp(8),dp(8),dp(8),dp(8));info.setOnClickListener(v->showLiveDiagnostics());info.setContentDescription("点击查看直播诊断信息");main.addView(info,new LinearLayout.LayoutParams(-1,dp(62)));
    video=new PlayerView(this);int liveAspect=getSharedPreferences("mytv",0).getInt("live_aspect_mode",0);video.setResizeMode(liveAspect==1?androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM:liveAspect==2?androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL:androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT);// 按原始比例完整显示，避免部分直播源全屏时被放大裁切。直播采用实时电视控制：不显示进度条、快退/快进和暂停控制；音量仍由电视遥控器系统音量键控制。
    video.setUseController(false);video.setFocusable(true);video.setFocusableInTouchMode(true);video.setBackgroundColor(Color.BLACK);video.setOnClickListener(v->{if(fullScreenPlayback){if(fullscreenControlsVisible)hideFullscreenControlsNow();else showFullscreenControls();}});fullscreenMenuButton=new TextView(this);fullscreenMenuButton.setText("☰ 频道选择");fullscreenMenuButton.setTextColor(Color.WHITE);fullscreenMenuButton.setTextSize(16);fullscreenMenuButton.setGravity(Gravity.CENTER);fullscreenMenuButton.setPadding(dp(14),dp(9),dp(14),dp(9));fullscreenMenuButton.setBackground(makeButtonBg(Color.rgb(20,35,58),false));fullscreenMenuButton.setFocusable(true);fullscreenMenuButton.setClickable(true);fullscreenMenuButton.setElevation(dp(12));fullscreenMenuButton.setOnClickListener(v->showFullscreenChannelMenu());video.addView(fullscreenMenuButton,new FrameLayout.LayoutParams(-2,dp(48),Gravity.TOP|Gravity.LEFT));fullscreenMenuButton.setVisibility(View.GONE);channelZapOverlay=new TextView(this);channelZapOverlay.setTextColor(Color.WHITE);channelZapOverlay.setTextSize(17);channelZapOverlay.setTypeface(null,android.graphics.Typeface.BOLD);channelZapOverlay.setMaxWidth(dp(420));channelZapOverlay.setMaxLines(2);channelZapOverlay.setEllipsize(android.text.TextUtils.TruncateAt.END);channelZapOverlay.setPadding(dp(12),dp(7),dp(12),dp(7));GradientDrawable zapBg=new GradientDrawable();zapBg.setColor(0xDD101A2A);zapBg.setCornerRadius(dp(9));zapBg.setStroke(dp(1),0xFF6EA8E8);channelZapOverlay.setBackground(zapBg);channelZapOverlay.setElevation(dp(16));channelZapOverlay.setClickable(true);channelZapOverlay.setContentDescription("点击此状态框查看直播诊断记录");channelZapOverlay.setOnClickListener(v->showLiveDiagnostics());channelZapOverlay.setVisibility(View.GONE);FrameLayout.LayoutParams zapParams=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);zapParams.topMargin=dp(16);video.addView(channelZapOverlay,zapParams);channelNameOverlay=new TextView(this);channelNameOverlay.setTextColor(Color.WHITE);channelNameOverlay.setTextSize(15);channelNameOverlay.setTypeface(null,android.graphics.Typeface.BOLD);channelNameOverlay.setPadding(dp(12),dp(8),dp(12),dp(8));channelNameOverlay.setMaxWidth(dp(420));channelNameOverlay.setEllipsize(android.text.TextUtils.TruncateAt.END);GradientDrawable nameBg=new GradientDrawable();nameBg.setColor(0xD9101A2A);nameBg.setCornerRadius(dp(8));nameBg.setStroke(dp(2),Color.rgb(255,190,70));channelNameOverlay.setBackground(nameBg);channelNameOverlay.setElevation(dp(15));channelNameOverlay.setVisibility(View.GONE);FrameLayout.LayoutParams nameParams=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.LEFT);nameParams.leftMargin=dp(14);nameParams.bottomMargin=dp(16);video.addView(channelNameOverlay,nameParams);fullscreenSourceButton=new TextView(this);fullscreenSourceButton.setText("换源");fullscreenSourceButton.setTextColor(Color.WHITE);fullscreenSourceButton.setTextSize(15);fullscreenSourceButton.setGravity(Gravity.CENTER);fullscreenSourceButton.setPadding(dp(14),dp(9),dp(14),dp(9));fullscreenSourceButton.setBackground(makeButtonBg(Color.rgb(20,35,58),false));fullscreenSourceButton.setElevation(dp(12));fullscreenSourceButton.setFocusable(true);fullscreenSourceButton.setClickable(true);fullscreenSourceButton.setOnClickListener(v->showSourcePicker());FrameLayout.LayoutParams sourceParams=new FrameLayout.LayoutParams(-2,dp(46),Gravity.TOP|Gravity.RIGHT);sourceParams.topMargin=dp(8);sourceParams.rightMargin=dp(8);video.addView(fullscreenSourceButton,sourceParams);fullscreenSourceButton.setVisibility(View.GONE);fullscreenFavoriteButton=new TextView(this);fullscreenFavoriteButton.setText("☆ 收藏");fullscreenFavoriteButton.setTextColor(Color.WHITE);fullscreenFavoriteButton.setTextSize(15);fullscreenFavoriteButton.setGravity(Gravity.CENTER);fullscreenFavoriteButton.setPadding(dp(12),dp(9),dp(12),dp(9));fullscreenFavoriteButton.setBackground(makeButtonBg(Color.rgb(20,35,58),false));fullscreenFavoriteButton.setElevation(dp(12));fullscreenFavoriteButton.setFocusable(true);fullscreenFavoriteButton.setClickable(true);fullscreenFavoriteButton.setContentDescription("收藏当前频道");fullscreenFavoriteButton.setOnClickListener(v->toggleCurrentLiveFavorite());FrameLayout.LayoutParams favoriteParams=new FrameLayout.LayoutParams(-2,dp(46),Gravity.TOP|Gravity.RIGHT);favoriteParams.topMargin=dp(8);favoriteParams.rightMargin=dp(76);video.addView(fullscreenFavoriteButton,favoriteParams);fullscreenFavoriteButton.setVisibility(View.GONE);networkSpeedOverlay=new TextView(this);networkSpeedOverlay.setTextColor(Color.WHITE);networkSpeedOverlay.setTextSize(13);networkSpeedOverlay.setTypeface(null,android.graphics.Typeface.BOLD);networkSpeedOverlay.setPadding(dp(10),dp(6),dp(10),dp(6));GradientDrawable speedBg=new GradientDrawable();speedBg.setColor(0x99000000);speedBg.setCornerRadius(dp(7));networkSpeedOverlay.setBackground(speedBg);networkSpeedOverlay.setText("接收 0 KB/s");networkSpeedOverlay.setVisibility(getSharedPreferences("mytv",0).getBoolean("show_network_speed",false)?View.VISIBLE:View.GONE);FrameLayout.LayoutParams speedParams=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.RIGHT);speedParams.rightMargin=dp(12);speedParams.bottomMargin=dp(12);video.addView(networkSpeedOverlay,speedParams);main.addView(video,new LinearLayout.LayoutParams(-1,0,1));
    root.addView(cats,new LinearLayout.LayoutParams(dp(88),-1));root.addView(channelPane,new LinearLayout.LayoutParams(dp(220),-1));root.addView(main,new LinearLayout.LayoutParams(0,-1,1));setContentView(root);
    search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int after){}public void onTextChanged(CharSequence s,int st,int before,int count){livePageIndex=0;if(pendingSearchRefresh!=null)uiHandler.removeCallbacks(pendingSearchRefresh);pendingSearchRefresh=()->refresh();uiHandler.postDelayed(pendingSearchRefresh,220);}public void afterTextChanged(android.text.Editable e){}});
    refresh();
    root.post(()->{if(!fullScreenPlayback&&root.findFocus()==null&&catItems.getChildCount()>0)catItems.getChildAt(0).requestFocus();});
    if(!channels.isEmpty())info.setText("已载入 "+channels.size()+" 个频道 · 选择频道开始播放");
    // Restore the last channel only after the first frame is on screen. Player creation
    // can be expensive on older Android TV boxes and should not block app entry.
    // Last-channel restoration is scheduled after asynchronous catalogue recovery in onCreate.
    updateNetworkSpeedMonitor();
  }
  private void addButton(LinearLayout p,String t,View.OnClickListener l){Button b=new Button(this);b.setText(t);b.setTextSize(17);b.setMinHeight(dp(54));b.setFocusable(true);b.setFocusableInTouchMode(true);b.setOnFocusChangeListener((v,has)->{v.setBackgroundTintList(android.content.res.ColorStateList.valueOf(has?Color.rgb(38,110,190):Color.rgb(35,45,62)));});b.setOnClickListener(l);b.setId(View.generateViewId());b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(35,45,62)));b.setTextColor(Color.WHITE);menuButtons.add(b);p.addView(b,new LinearLayout.LayoutParams(-1,dp(58)));}
  // Do not forward every remote-control key to PlayerView.
  // Doing so steals DPAD focus from AlertDialog lists on Android TV.
  private void scheduleAutomaticSourceUpdates(){
    WorkManager wm=WorkManager.getInstance(this);
    boolean enabled=getSharedPreferences("mytv",0).getBoolean("auto_source_update",true);
    if(!enabled){wm.cancelUniqueWork("mytv_periodic_source_update");return;}
    Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    PeriodicWorkRequest request=new PeriodicWorkRequest.Builder(SourceUpdateWorker.class,24,TimeUnit.HOURS)
        .setConstraints(constraints).build();
    wm.enqueueUniquePeriodicWork("mytv_periodic_source_update",ExistingPeriodicWorkPolicy.KEEP,request);
  }
  private void toggleAutomaticSourceUpdates(){
    android.content.SharedPreferences p=getSharedPreferences("mytv",0);
    boolean enabled=!p.getBoolean("auto_source_update",true);
    p.edit().putBoolean("auto_source_update",enabled).apply();
    if(enabled)scheduleAutomaticSourceUpdates();else WorkManager.getInstance(this).cancelUniqueWork("mytv_periodic_source_update");
    toast(enabled?"后台自动更新已开启（有网络时约每 24 小时检查）":"后台自动更新已关闭；仍可在设置中手动更新");
  }
  private void startManualSourceUpdate(){
    Constraints constraints=new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    OneTimeWorkRequest request=new OneTimeWorkRequest.Builder(SourceUpdateWorker.class).setConstraints(constraints).setInputData(new Data.Builder().putBoolean("manual",true).build()).build();
    WorkManager.getInstance(this).enqueueUniqueWork("mytv_manual_source_update",ExistingWorkPolicy.REPLACE,request);
    toast("已提交频道源更新；更新完成后会自动合并，不会打断当前播放");
    WorkManager.getInstance(this).getWorkInfoById(request.getId()).addListener(()->{
      try{
        WorkInfo result=WorkManager.getInstance(this).getWorkInfoById(request.getId()).get();
        if(result!=null&&result.getState()==WorkInfo.State.SUCCEEDED){
          runOnUiThread(()->{reloadChannelsAfterSourceUpdate();showSourceUpdateStatus();});
        }else if(result!=null&&result.getState()==WorkInfo.State.FAILED){
          runOnUiThread(()->toast("频道源更新失败，请检查网络后重试"));
        }
      }catch(Exception ignored){}
    },worker);
  }
  private void reloadChannelsAfterSourceUpdate(){
    String keepIdentity="";
    if(selected>=0&&selected<channels.size())keepIdentity=identity(channels.get(selected).name,channels.get(selected).group,channels.get(selected).url);
    try{
      android.content.SharedPreferences p=getSharedPreferences("mytv",0);
      org.json.JSONArray a=new org.json.JSONArray(p.getString("channels","[]"));
      ArrayList<Channel> updated=new ArrayList<>();
      for(int i=0;i<a.length();i++){
        org.json.JSONObject o=a.getJSONObject(i);
        Channel c=new Channel(o.getString("name"),o.getString("url"),o.optString("group",""));
        org.json.JSONArray src=o.optJSONArray("sources");
        if(src!=null){c.backups.clear();for(int j=0;j<src.length();j++){String u=src.optString(j);if(u.startsWith("http://")||u.startsWith("https://"))c.backups.add(u);}if(c.backups.isEmpty())c.backups.add(c.url);}
        updated.add(c);
      }
      synchronized(channels){channels.clear();channels.addAll(updated);}
      favorites.clear();favorites.addAll(p.getStringSet("fav",new HashSet<>()));
      rebuildChannelIndexes();
      selected=-1;
      if(!keepIdentity.isEmpty())for(int i=0;i<channels.size();i++)if(identity(channels.get(i).name,channels.get(i).group,channels.get(i).url).equals(keepIdentity)){selected=i;break;}
      refresh();
      if(selected>=0)info.setText("频道源更新完成，当前仍保留原播放画面："+channels.get(selected).name+"。如需使用新备用源，可在卡顿时自动切换或手动切换。");
    }catch(Exception e){info.setText("更新已完成，但刷新频道列表失败："+e.getMessage());}
  }
  private void showSourceUpdateStatus(){
    android.content.SharedPreferences p=getSharedPreferences("mytv",0);
    String time=p.getString("source_update_time","尚未更新");
    String result=p.getString("source_update_result","尚无更新记录");
    new AlertDialog.Builder(this).setTitle("频道源更新状态")
      .setMessage("后台自动更新："+(p.getBoolean("auto_source_update",true)?"开启":"关闭")+"（有网络时约每 24 小时检查一次）\\n上次检查："+time+"\\n更新结果："+result+"\\n\\n说明：更新会保留已有频道和备用源；新地址会先做连通性检查。直播是否能播放仍可能受地区、版权和源站限制。")
      .setPositiveButton("立即更新",(d,w)->startManualSourceUpdate()).setNegativeButton("关闭",null).show();
  }
  private void decoderSettingsDialog(){
    android.content.SharedPreferences prefs=getSharedPreferences("mytv",0);
    int current=prefs.getInt("decoder_mode",0);
    String[] modes={"自动解码（系统选择）","兼容解码（启用解码器回退，推荐无声时尝试）"};
    new AlertDialog.Builder(this).setTitle("解码与声音设置").setSingleChoiceItems(modes,current,(dialog,which)->{
      prefs.edit().putInt("decoder_mode",which).apply();
      dialog.dismiss();
      if(selected>=0&&selected<channels.size()){
        int channel=selected;
        releaseLivePlayerSafely();
        play(channel);
      }
      toast(which==0?"已切换为自动解码":"已切换为兼容解码；如果仍无声音，可能是音频格式或音轨不兼容");
    }).setNegativeButton("关闭",null).show();
  }
  private void officialDialog(){
    String[] categories={"央视频道（CCTV）","省级卫视","各省市地方频道","港澳台频道","国内影视与节目"};
    new AlertDialog.Builder(this).setTitle("国内直播频道分类")
      .setItems(categories,(dialog,which)->{
        if(which==0) openOfficialList("央视频道",new String[]{"央视网直播","央视网节目官网"},new String[]{"https://tv.cctv.com/live/","https://cctv.cntv.cn/"});
        else if(which==1) openOfficialList("省级卫视",new String[]{"北京卫视","东方卫视","江苏卫视","浙江卫视","湖南卫视","广东卫视","深圳卫视","四川卫视"},new String[]{"https://www.btime.com/","https://www.kankanews.com/","https://live.jstv.com/","https://tv.cztv.com/live1","https://www.mgtv.com/","https://www.gdtv.com.cn/","https://www.cutv.com/","https://www.sctv.com/"});
        else if(which==2) new AlertDialog.Builder(this).setTitle("选择省份/地区").setItems(new String[]{"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆","香港","澳门","台湾"},(d,p)->{String region=new String[]{"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆","香港","澳门","台湾"}[p];String target="https://local.cctv.cn/";String label="央视网地方频道导航";if(region.equals("福建")){target="https://live.fjtv.net/";label="福建网络广播电视";}else if(region.equals("浙江")){target="https://tv.cztv.com/";label="浙江网络广播电视";}else if(region.equals("江苏")){target="https://live.jstv.com/";label="江苏网络广播电视";}else if(region.equals("广东")){target="https://www.gdtv.com.cn/";label="广东广播电视台";}else if(region.equals("四川")){target="https://www.sctv.com/";label="四川广播电视台";}else if(region.equals("上海")){target="https://www.kankanews.com/";label="看看新闻（上海广播电视台）";}else if(region.equals("香港")){target="https://www.rthk.hk/tv";label="香港电台 RTHK";}else if(region.equals("澳门")){target="https://www.tdm.com.mo/";label="澳门广播电视 TDM";}else if(region.equals("台湾")){target="https://www.pts.org.tw/";label="台湾公共电视 PTS";}final String dest=target;final String destName=label;new AlertDialog.Builder(this).setTitle(region+" · "+destName).setMessage("打开该地区的官方/电视台网站入口。页面是否提供直播及能否在当前网络播放，以网站实际情况为准；其他地区暂用央视网地方频道导航。").setPositiveButton("打开",(x,y)->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(dest)));}catch(Exception e){toast("无法打开，请检查浏览器");}}).setNegativeButton("取消",null).show();}).setNegativeButton("返回",null).show();
        else if(which==3) openOfficialList("港澳台频道",new String[]{"香港电台 RTHK","香港无线新闻 TVB News","澳门广播电视 TDM","台湾公共电视 PTS"},new String[]{"https://www.rthk.hk/tv","https://news.tvb.com/","https://www.tdm.com.mo/","https://www.pts.org.tw/"});
        else if(which==4) openOfficialList("国内影视与节目",new String[]{"央视网","央视频","爱奇艺","腾讯视频","优酷","芒果TV","哔哩哔哩"},new String[]{"https://cctv.cntv.cn/","https://www.yangshipin.cn/","https://www.iqiyi.com/","https://v.qq.com/","https://www.youku.com/","https://www.mgtv.com/","https://www.bilibili.com/"});
      }).setNegativeButton("关闭",null).show();
  }
  private void openOfficialList(String title,String[] names,String[] urls){
    new AlertDialog.Builder(this).setTitle(title).setItems(names,(dialog,which)->{
      try{Intent i=new Intent(Intent.ACTION_VIEW,Uri.parse(urls[which]));startActivity(i);}
      catch(Exception e){toast("无法打开，请检查电视是否安装浏览器或对应官方应用");}
    }).setNegativeButton("返回",null).show();
  }
  private interface ChoiceAction{void onChoice(int which);}
  private void showHoverChoiceDialog(String title,String[] choices,String negative,ChoiceAction action){
    showHoverChoiceDialog(title,choices,negative,-1,action);
  }
  private void showHoverChoiceDialog(String title,String[] choices,String negative,int selectedIndex,ChoiceAction action){
    final int normal=Color.rgb(25,39,59);
    final int hoverColor=Color.rgb(35,91,139);
    final int[] activeChoice={selectedIndex};
    final int[] hoveredChoice={-1};
    android.widget.ListView listView=new android.widget.ListView(this);
    listView.setFocusable(true);
    listView.setFocusableInTouchMode(true);
    // Redraw hover and D-pad selection independently. A mouse movement must
    // never mutate the ListView's actual selected/focused row.
    final Runnable redrawChoiceRows=()->{
      for(int i=0;i<listView.getChildCount();i++){
        View child=listView.getChildAt(i);
        int childPosition=listView.getFirstVisiblePosition()+i;
        if(childPosition==hoveredChoice[0]){
          GradientDrawable bg=new GradientDrawable();bg.setColor(hoverColor);bg.setCornerRadius(dp(6));
          bg.setStroke(dp(2),Color.rgb(125,205,255));child.setBackground(bg);
        }else child.setBackground(makeButtonBg(normal,childPosition==activeChoice[0]));
      }
    };
    listView.setDivider(new android.graphics.drawable.ColorDrawable(Color.rgb(55,72,94)));
    listView.setDividerHeight(dp(1));
    listView.setSelector(android.R.color.transparent);
    listView.setItemsCanFocus(false);
    listView.setChoiceMode(android.widget.ListView.CHOICE_MODE_SINGLE);
    android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,choices){
      @Override public android.view.View getView(int position,android.view.View convertView,android.view.ViewGroup parent){
        android.widget.TextView row=convertView instanceof android.widget.TextView?(android.widget.TextView)convertView:new android.widget.TextView(MainActivity.this);
        row.setTag(position);
        row.setText(getItem(position));row.setTextColor(Color.WHITE);row.setTextSize(16);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(18),dp(11),dp(12),dp(11));
        row.setMinHeight(dp(48));row.setFocusable(false);row.setClickable(false);
        row.setBackground(makeButtonBg(normal,position==activeChoice[0]));
        row.setOnHoverListener((v,event)->{
          int act=event.getActionMasked();
          int rowPosition=v.getTag() instanceof Integer?(Integer)v.getTag():-1;
          if(act==android.view.MotionEvent.ACTION_HOVER_ENTER||act==android.view.MotionEvent.ACTION_HOVER_MOVE){
            if(rowPosition>=0)hoveredChoice[0]=rowPosition;
            redrawChoiceRows.run();
            return true;
          }else if(act==android.view.MotionEvent.ACTION_HOVER_EXIT){
            if(hoveredChoice[0]==rowPosition)hoveredChoice[0]=-1;
            redrawChoiceRows.run();
            return true;
          }
          return false;
        });
        return row;
      }
    };
    listView.setAdapter(adapter);
    listView.setPadding(dp(12),dp(4),dp(12),dp(4));
    listView.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
      public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
        activeChoice[0]=position;
        redrawChoiceRows.run();
      }
      public void onNothingSelected(android.widget.AdapterView<?> parent){}
    });
    listView.setOnHoverListener((v,event)->{
      int act=event.getActionMasked();
      if(act==android.view.MotionEvent.ACTION_HOVER_MOVE||act==android.view.MotionEvent.ACTION_HOVER_ENTER){
        int position=listView.pointToPosition((int)event.getX(),(int)event.getY());
        hoveredChoice[0]=position>=0?position:-1;
        redrawChoiceRows.run();
      }else if(act==android.view.MotionEvent.ACTION_HOVER_EXIT){
        hoveredChoice[0]=-1;
        redrawChoiceRows.run();
      }
      return false;
    });
    LinearLayout content=new LinearLayout(this);content.setOrientation(1);
    LinearLayout topRow=new LinearLayout(this);topRow.setOrientation(0);topRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView heading=new TextView(this);heading.setText(title);heading.setTextColor(Color.WHITE);heading.setTextSize(18);heading.setTypeface(null,android.graphics.Typeface.BOLD);
    topRow.addView(heading,new LinearLayout.LayoutParams(0,dp(48),1f));
    Button cancel=new Button(this);cancel.setText(negative);cancel.setAllCaps(false);cancel.setTextSize(13);
    styleTvButton(cancel,Color.rgb(65,78,96));
    topRow.addView(cancel,new LinearLayout.LayoutParams(dp(88),dp(40)));
    content.addView(topRow,new LinearLayout.LayoutParams(-1,dp(48)));
    content.addView(listView,new LinearLayout.LayoutParams(-1,0,1f));
    AlertDialog dialog=new AlertDialog.Builder(this).setView(content).create();
    cancel.setOnClickListener(v->dialog.dismiss());
    listView.setOnItemClickListener((parent,view,position,id)->{
      int actual=listView.getPositionForView(view);
      if(actual<0)actual=position;
      if(actual<0||actual>=choices.length)return;
      dialog.dismiss();
      action.onChoice(actual);
    });
    dialog.show();
    // Give D-pad users a deterministic starting point in the choice list.
    listView.post(()->{
      if(!dialog.isShowing()||choices.length==0)return;
      int initial=selectedIndex>=0&&selectedIndex<choices.length?selectedIndex:0;
      listView.setSelection(initial);
      listView.requestFocus();
    });
    if(dialog.getWindow()!=null){
      int screenW=getResources().getDisplayMetrics().widthPixels;
      int screenH=getResources().getDisplayMetrics().heightPixels;
      boolean touch=isTouchDevice();
      int width=(int)(screenW*(touch?0.92f:0.58f));
      int height=Math.min(dp(560),(int)(screenH*(touch?0.76f:0.80f)));
      dialog.getWindow().setLayout(width,height);
    }
  }
  private void showProvinceDialog(){
    String[] provinces={"全部地方台","北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆"};
    showHoverChoiceDialog("选择省级地区",provinces,"取消",which->{
      favoriteMode=false;
      localRegionFilterActive=true;activeCategory="地方";activeLocalProvince=null;activeLocalCity=null;
      if(which==0){refresh();info.setText("显示全部地方台");}
      else showCityDialog(provinces[which]);
    });
  }
  private String[] citiesForProvince(String p){
    switch(p){
      case "北京":return new String[]{"北京"};
      case "天津":return new String[]{"天津"};
      case "河北":return new String[]{"石家庄","唐山","秦皇岛","邯郸","邢台","保定","张家口","承德","沧州","廊坊","衡水"};
      case "山西":return new String[]{"太原","大同","朔州","忻州","阳泉","长治","晋城","晋中","运城","临汾","吕梁"};
      case "内蒙古":return new String[]{"呼和浩特","包头","乌海","赤峰","通辽","鄂尔多斯","呼伦贝尔","巴彦淖尔","乌兰察布","兴安","锡林郭勒","阿拉善"};
      case "辽宁":return new String[]{"沈阳","大连","鞍山","抚顺","本溪","丹东","锦州","营口","阜新","辽阳","盘锦","铁岭","朝阳","葫芦岛"};
      case "吉林":return new String[]{"长春","吉林市","四平","辽源","通化","白山","松原","白城","延边"};
      case "黑龙江":return new String[]{"哈尔滨","齐齐哈尔","牡丹江","佳木斯","大庆","鸡西","鹤岗","双鸭山","伊春","七台河","黑河","绥化","大兴安岭"};
      case "上海":return new String[]{"上海"};
      case "江苏":return new String[]{"南京","苏州","无锡","常州","南通","镇江","扬州","淮安","连云港","盐城","宿迁","泰州","徐州"};
      case "浙江":return new String[]{"杭州","宁波","温州","嘉兴","湖州","绍兴","金华","衢州","舟山","台州","丽水"};
      case "安徽":return new String[]{"合肥","芜湖","蚌埠","淮南","马鞍山","淮北","铜陵","安庆","黄山","滁州","阜阳","宿州","六安","亳州","池州","宣城"};
      case "福建":return new String[]{"福州","厦门","莆田","三明","泉州","漳州","南平","龙岩","宁德"};
      case "江西":return new String[]{"南昌","景德镇","萍乡","九江","新余","鹰潭","赣州","吉安","宜春","抚州","上饶"};
      case "山东":return new String[]{"济南","青岛","淄博","枣庄","东营","烟台","潍坊","济宁","泰安","威海","日照","临沂","德州","聊城","滨州","菏泽"};
      case "河南":return new String[]{"郑州","开封","洛阳","平顶山","安阳","鹤壁","新乡","焦作","濮阳","许昌","漯河","三门峡","南阳","商丘","信阳","周口","驻马店"};
      case "湖北":return new String[]{"武汉","黄石","十堰","宜昌","襄阳","鄂州","荆门","孝感","荆州","黄冈","咸宁","随州","恩施","仙桃","潜江","天门"};
      case "湖南":return new String[]{"长沙","株洲","湘潭","衡阳","邵阳","岳阳","常德","张家界","益阳","郴州","永州","怀化","娄底","湘西"};
      case "广东":return new String[]{"广州","深圳","珠海","汕头","佛山","韶关","湛江","肇庆","江门","茂名","惠州","梅州","汕尾","河源","阳江","清远","东莞","中山","潮州","揭阳","云浮"};
      case "广西":return new String[]{"南宁","柳州","桂林","梧州","北海","防城港","钦州","贵港","玉林","百色","贺州","河池","来宾","崇左"};
      case "海南":return new String[]{"海口","三亚","三沙","儋州"};
      case "重庆":return new String[]{"重庆"};
      case "四川":return new String[]{"成都","自贡","攀枝花","泸州","德阳","绵阳","广元","遂宁","内江","乐山","南充","眉山","宜宾","广安","达州","雅安","巴中","资阳","阿坝","甘孜","凉山"};
      case "贵州":return new String[]{"贵阳","六盘水","遵义","安顺","毕节","铜仁","黔西南","黔东南","黔南"};
      case "云南":return new String[]{"昆明","曲靖","玉溪","保山","昭通","丽江","普洱","临沧","楚雄","红河","文山","西双版纳","大理","德宏","怒江","迪庆"};
      case "西藏":return new String[]{"拉萨","日喀则","昌都","林芝","山南","那曲","阿里"};
      case "陕西":return new String[]{"西安","铜川","宝鸡","咸阳","渭南","延安","汉中","榆林","安康","商洛"};
      case "甘肃":return new String[]{"兰州","嘉峪关","金昌","白银","天水","武威","张掖","平凉","酒泉","庆阳","定西","陇南","临夏","甘南"};
      case "青海":return new String[]{"西宁","海东","海北","黄南","海南州","果洛","玉树","海西"};
      case "宁夏":return new String[]{"银川","石嘴山","吴忠","固原","中卫"};
      case "新疆":return new String[]{"乌鲁木齐","克拉玛依","吐鲁番","哈密","昌吉","博尔塔拉","巴音郭楞","阿克苏","克孜勒苏","喀什","和田","伊犁","塔城","阿勒泰","兵团"};
      default:return new String[0];
    }
  }
  private void showCityDialog(String province){
    String[] cities=citiesForProvince(province);
    String[] choices=new String[cities.length+1];choices[0]="全部"+province+"频道";
    System.arraycopy(cities,0,choices,1,cities.length);
    showHoverChoiceDialog(province+" · 选择城市",choices,"返回",w->{
      favoriteMode=false;
      localRegionFilterActive=true;activeCategory="地方";activeLocalProvince=province;
      if(w==0){activeLocalCity=null;info.setText("正在显示："+province+" 地方频道");}
      else{activeLocalCity=cities[w-1];info.setText("正在筛选："+province+" · "+activeLocalCity+" 频道");}
      refresh();
    });
  }
  private String regionalMetadata(Channel c){
    if(c==null)return "";
    return (c.name+" "+c.group+" "+c.url).toLowerCase(Locale.ROOT)
        .replace("臺","台").replace("廣","广");
  }
  private boolean hasRegionalToken(String metadata,String token){
    return token!=null&&!token.isEmpty()&&metadata.contains(token.toLowerCase(Locale.ROOT));
  }
  private String explicitProvinceIn(String metadata){
    String[] names={"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆"};
    for(String p:names)if(metadata.contains(p))return p;
    String[][] aliases={{"beijing","北京"},{"tianjin","天津"},{"hebei","河北"},{"shanxi","山西"},{"inner mongolia","内蒙古"},{"liaoning","辽宁"},{"jilin","吉林"},{"heilongjiang","黑龙江"},{"shanghai","上海"},{"jiangsu","江苏"},{"zhejiang","浙江"},{"anhui","安徽"},{"fujian","福建"},{"jiangxi","江西"},{"shandong","山东"},{"henan","河南"},{"hubei","湖北"},{"hunan","湖南"},{"guangdong","广东"},{"guangxi","广西"},{"hainan","海南"},{"chongqing","重庆"},{"sichuan","四川"},{"guizhou","贵州"},{"yunnan","云南"},{"tibet","西藏"},{"shaanxi","陕西"},{"gansu","甘肃"},{"qinghai","青海"},{"ningxia","宁夏"},{"xinjiang","新疆"}};
    for(String[] a:aliases)if(metadata.contains(a[0]))return a[1];
    return "";
  }
  private boolean isSatelliteChannel(Channel c){
    String metadata=regionalMetadata(c);
    String group=c==null||c.group==null?"":c.group.toLowerCase(Locale.ROOT);
    return metadata.contains("卫视")||group.equals("卫视")||group.contains("satellite");
  }
  private boolean matchesProvinceLocal(Channel c,String province){
    if(c==null||province==null||isSatelliteChannel(c))return false;
    String metadata=regionalMetadata(c);
    String explicit=explicitProvinceIn(metadata);
    if(!explicit.isEmpty()&&!explicit.equals(province))return false;
    if(hasRegionalToken(metadata,province))return true;
    for(String city:citiesForProvince(province)){
      if(hasRegionalToken(metadata,city))return true;
    }
    // Avoid assigning a city-only label to the wrong province when city names collide.
    if(!explicit.isEmpty())return false;
    return false;
  }
  private boolean isLocalChannel(Channel c){
    if(c==null||isSatelliteChannel(c))return false;
    String metadata=regionalMetadata(c);
    if(metadata.contains("地方")||metadata.contains("local"))return true;
    if(!explicitProvinceIn(metadata).isEmpty())return true;
    String[] provinces={"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆"};
    for(String province:provinces)for(String city:citiesForProvince(province)){
      if(hasRegionalToken(metadata,city))return true;
    }
    return false;
  }
  private boolean matchesProvinceCity(Channel c,String province,String city){
    if(c==null||province==null||city==null||isSatelliteChannel(c))return false;
    String metadata=regionalMetadata(c);
    String explicit=explicitProvinceIn(metadata);
    if(!explicit.isEmpty()&&!explicit.equals(province))return false;
    if(!java.util.Arrays.asList(citiesForProvince(province)).contains(city))return false;
    return hasRegionalToken(metadata,city)||(hasRegionalToken(metadata,province)&&citiesForProvince(province).length==1);
  }
  private boolean matchesLocalRegion(Channel c){
    if(!localRegionFilterActive)return true;
    if(activeLocalProvince==null)return isLocalChannel(c);
    if(activeLocalCity==null)return matchesProvinceLocal(c,activeLocalProvince);
    return matchesProvinceCity(c,activeLocalProvince,activeLocalCity);
  }
  private boolean categoryMatch(Channel c,String cat){
    String x=(c.name+" "+c.group).toLowerCase(Locale.ROOT);
    String g=c.group.toLowerCase(Locale.ROOT);
    if(cat.equals("自建频道"))return "自建频道".equals(g)||"自定义".equals(g);
    if(cat.startsWith("城市:")){
      String city=cat.substring(3);
      String metadata=regionalMetadata(c);
      if(isSatelliteChannel(c))return false;
      String explicit=explicitProvinceIn(metadata);
      if(!explicit.isEmpty()){
        for(String province:new String[]{"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆"}){
          if(explicit.equals(province)&&!java.util.Arrays.asList(citiesForProvince(province)).contains(city))return false;
        }
      }
      return hasRegionalToken(metadata,city);
    }
    String[] provinceNames={"北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江","上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南","重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆"};
    for(String province:provinceNames)if(cat.equals(province))return matchesProvinceLocal(c,province);
    if(cat.equals("全球频道"))return true;
    if(cat.equals("娱乐频道"))return g.contains("entertainment")||g.contains("comedy")||g.contains("music")||g.contains("lifestyle")||g.contains("movies")||g.contains("animation")||g.contains("series")||g.contains("culture")||g.contains("family")||g.contains("kids")||g.contains("children")||g.contains("documentary")||g.contains("cartoon")||g.contains("娱乐")||g.contains("综艺")||g.contains("音乐")||g.contains("电影")||g.contains("喜剧")||g.contains("生活")||g.contains("少儿")||g.contains("动画")||g.contains("纪录");
    if(cat.equals("央视"))return identity(c.name,c.group).startsWith("CCTV-")||x.contains("cctv")||x.contains("央视")||x.contains("中央电视台")||g.equals("cctv");
    if(cat.equals("卫视"))return x.contains("卫视")||g.equals("卫视")||g.contains("satellite");
    if(cat.equals("港澳台"))return RegionCategoryPolicy.isHongKongMacauTaiwan(c.name,c.group);
    if(cat.equals("国际新闻"))return g.contains("international news")||g.contains("国际新闻")||x.contains("al jazeera")||x.contains("france 24")||x.contains("dw ")||x.contains("abc news");
    if(cat.equals("体育"))return g.contains("sports")||g.contains("体育");
    if(cat.equals("天气"))return g.contains("weather")||g.contains("天气")||x.contains("气象");
    if(cat.equals("教育"))return g.contains("education")||g.contains("教育");
    if(cat.equals("中国"))return g.equals("中国")||g.equals("china")||x.contains("中国");
    if(cat.equals("地方"))return isLocalChannel(c);
    return false;
  }
  private void refresh(){
    if(list==null||search==null)return;
    int previousFocusedIndex=-1;
    View currentFocus=rootLayout==null?null:rootLayout.findFocus();
    if(currentFocus!=null&&currentFocus.getTag() instanceof Integer)previousFocusedIndex=(Integer)currentFocus.getTag();
    list.removeAllViews();String q=search.getText().toString().toLowerCase(Locale.ROOT);
    final boolean customCategory=activeCategory.equals("自建频道");
    if(customCategory){
      TextView customHeader=new TextView(this);
      customHeader.setText("自建频道\\n添加自己的频道、网站播放列表入口；保存后会记住配置。");
      customHeader.setTextColor(Color.WHITE);customHeader.setTextSize(14);
      customHeader.setPadding(dp(10),dp(10),dp(10),dp(10));
      list.addView(customHeader,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout customActions=new LinearLayout(this);customActions.setOrientation(0);
      Button customAdd=new Button(this);customAdd.setText("添加频道");customAdd.setAllCaps(false);styleTvButton(customAdd,Color.rgb(26,100,160));customAdd.setOnClickListener(v->addDialog());
      Button customUrl=new Button(this);customUrl.setText("输入网站入口");customUrl.setAllCaps(false);styleTvButton(customUrl,Color.rgb(35,55,78));customUrl.setOnClickListener(v->urlDialog());
      customActions.addView(customAdd,new LinearLayout.LayoutParams(0,dp(52),1));
      customActions.addView(customUrl,new LinearLayout.LayoutParams(0,dp(52),1));
      list.addView(customActions,new LinearLayout.LayoutParams(-1,dp(56)));
    }
    final int maxRows=60;int shown=0,totalMatches=0;
    ArrayList<Integer> visibleIndexes=new ArrayList<>();
    synchronized(channels){
      for(int i=0;i<channels.size();i++){
        Channel c=channels.get(i);
        if(activeGeoChannelKeys!=null&&!activeGeoChannelKeys.contains(c.key()))continue;
        if(favoriteMode&&!favorites.contains(c.key()))continue;
        if(localRegionFilterActive&&activeCategory.equals("地方")){
          if(!matchesLocalRegion(c))continue;
        }else if(!activeCategory.equals("全部")&&!activeCategory.equals("收藏")&&!categoryMatch(c,activeCategory))continue;
        if(!c.name.toLowerCase(Locale.ROOT).contains(q)&&!c.group.toLowerCase(Locale.ROOT).contains(q)
            &&!displayChannelName(c.name).toLowerCase(Locale.ROOT).contains(q))continue;
        visibleIndexes.add(i);
      }
      if(activeCategory.equals("央视")){
        visibleIndexes.sort((a,b)->{
          Channel ca=channels.get(a),cb=channels.get(b);
          int oa=cctvSortOrder(ca),ob=cctvSortOrder(cb);
          if(oa!=ob)return Integer.compare(oa,ob);
          return displayChannelName(ca.name).compareTo(displayChannelName(cb.name));
        });
      }
      totalMatches=visibleIndexes.size();
      int selectedPosition=selected>=0?visibleIndexes.indexOf(selected):-1;
      if(selectedPosition>=0)livePageIndex=selectedPosition/maxRows;
      int pageCount=Math.max(1,(visibleIndexes.size()+maxRows-1)/maxRows);
      if(livePageIndex>=pageCount)livePageIndex=pageCount-1;
      int pageStart=livePageIndex*maxRows;
      for(int row=0;row<visibleIndexes.size();row++){
        if(row<pageStart||row>=pageStart+maxRows)continue;
        int ix=visibleIndexes.get(row);
        Channel c=channels.get(ix);shown++;
        Button b=new Button(this);b.setTag(ix);
        String title=isCctvChannel(c)?displayChannelName(c.name):c.name;
        String group=isCctvChannel(c)?"":(c.group.isEmpty()?"":" · "+c.group);
        b.setText((ix==selected?"▶ ":"")+(favorites.contains(c.key())?"★ ":"")+title+group);
        if(ix==selected)b.setContentDescription("当前正在播放："+title);
        b.setTextSize(16);b.setMinHeight(dp(52));styleLiveChannelButton(b,Color.rgb(35,45,62));b.setOnClickListener(v->play(ix));
        b.setOnLongClickListener(v->{new AlertDialog.Builder(this).setItems(new String[]{favorites.contains(c.key())?"取消收藏":"加入收藏","查看/选择备用源（"+c.backups.size()+"个）","删除频道"},(d,w)->{if(w==0){if(!favorites.add(c.key()))favorites.remove(c.key());}else if(w==1){String[] opts=new String[c.backups.size()];for(int j=0;j<opts.length;j++)opts[j]="播放源 "+(j+1)+(j==0?"（主源）":"（备用）");new AlertDialog.Builder(this).setTitle(title+" · 播放源").setItems(opts,(dd,j)->{c.activeSource=j;play(ix);}).setNegativeButton("关闭",null).show();}else{channels.remove(ix);favorites.remove(c.key());rebuildChannelIndexes();}persist();refresh();}).show();return true;});
        list.addView(b);
      }
    }
    updateLivePaging(totalMatches);
    updateLiveChannelPresentation();
    if(totalMatches==0){
      TextView empty=new TextView(this);
      empty.setText(customCategory
        ?"还没有自建频道。点击上方“添加频道”或“输入网站入口”开始添加。"
        :"这个分类暂时没有匹配的频道。你可以导入播放列表，或更换分类/搜索关键词。");
      empty.setTextColor(Color.LTGRAY);empty.setTextSize(15);empty.setGravity(Gravity.CENTER);
      empty.setPadding(dp(18),dp(22),dp(18),dp(22));list.addView(empty,new LinearLayout.LayoutParams(-1,dp(180)));
    }
    if(totalMatches>maxRows){TextView more=new TextView(this);more.setText("共匹配 "+totalMatches+" 个频道，当前先显示 "+maxRows+" 个。请使用搜索缩小范围。");more.setTextColor(Color.LTGRAY);more.setPadding(dp(8),dp(12),dp(8),dp(12));list.addView(more);}
    final int restoreIndex=previousFocusedIndex;
    if(fullScreenPlayback&&fullscreenMenuPopup!=null&&fullscreenMenuPopup.isShowing())list.post(()->{
      if(fullscreenMenuPopup==null||!fullscreenMenuPopup.isShowing())return;
      View target=null;
      if(restoreIndex>=0){for(int i=0;i<list.getChildCount();i++){View child=list.getChildAt(i);if(child.getTag() instanceof Integer&&((Integer)child.getTag())==restoreIndex){target=child;break;}}}
      if(target==null&&selected>=0){for(int i=0;i<list.getChildCount();i++){View child=list.getChildAt(i);if(child.getTag() instanceof Integer&&((Integer)child.getTag())==selected){target=child;break;}}}
      if(target==null&&list.getChildCount()>0)target=list.getChildAt(0);
      if(target!=null)target.requestFocus();
    });
  }
  private int getCurrentLiveMatchCount(){
    if(channels==null)return 0;
    String q=search==null?"":search.getText().toString().toLowerCase(Locale.ROOT);
    int count=0;
    synchronized(channels){
      for(Channel c:channels){
        if(activeGeoChannelKeys!=null&&!activeGeoChannelKeys.contains(c.key()))continue;
        if(favoriteMode&&!favorites.contains(c.key()))continue;
        if(localRegionFilterActive&&activeCategory.equals("地方")){
          if(!matchesLocalRegion(c))continue;
        }else if(!activeCategory.equals("全部")&&!activeCategory.equals("收藏")&&!categoryMatch(c,activeCategory))continue;
        if(!c.name.toLowerCase(Locale.ROOT).contains(q)&&!c.group.toLowerCase(Locale.ROOT).contains(q)
            &&!displayChannelName(c.name).toLowerCase(Locale.ROOT).contains(q))continue;
        count++;
      }
    }
    return count;
  }
  private void updateLivePaging(int total){
    int pages=Math.max(1,(total+59)/60);
    if(livePageIndex>=pages)livePageIndex=pages-1;
    if(livePageStatus!=null)livePageStatus.setText("第 "+(livePageIndex+1)+" / "+pages+" 页");
    if(livePreviousPageButton!=null){
      boolean enabled=livePageIndex>0;livePreviousPageButton.setEnabled(enabled);
      livePreviousPageButton.setAlpha(enabled?1f:0.42f);
    }
    if(liveNextPageButton!=null){
      boolean enabled=livePageIndex+1<pages;liveNextPageButton.setEnabled(enabled);
      liveNextPageButton.setAlpha(enabled?1f:0.42f);
    }
  }
  private View findChannelRow(int channelIndex){
    if(channelIndex<0)return null;
    for(int i=0;i<list.getChildCount();i++){
      View child=list.getChildAt(i);
      if(child.getTag() instanceof Integer&&((Integer)child.getTag())==channelIndex)return child;
    }
    return null;
  }
  private void focusSelectedChannelInMenu(){
    if(!fullScreenPlayback||fullscreenMenuPopup==null||!fullscreenMenuPopup.isShowing())return;
    channelPane.post(()->{
      if(!fullScreenPlayback||fullscreenMenuPopup==null||!fullscreenMenuPopup.isShowing())return;
      View target=findChannelRow(selected);
      if(target==null&&list.getChildCount()>0)target=list.getChildAt(0);
      if(target==null)return;
      final View focusTarget=target;
      channelScroll.post(()->{
        channelScroll.scrollTo(0,Math.max(0,focusTarget.getTop()-dp(72)));
        focusTarget.requestFocus();
      });
    });
  }
  private void focusFirstChannelInMenu(){
    focusSelectedChannelInMenu();
  }
  private void chooseFile(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,10);}
  private boolean globalLoading=false; private boolean entertainmentLoading=false; private boolean chinaLoading=false; private boolean regionLoading=false;
  private int fetchAndMergePlaylists(String[] feeds,int timeoutMs,StringBuilder errors){
    ExecutorCompletionService<PlaylistFetchResult> completion=new ExecutorCompletionService<>(playlistFetchWorker);
    ArrayList<Future<PlaylistFetchResult>> tasks=new ArrayList<>();
    for(String address:feeds){
      tasks.add(completion.submit(()->{
        HttpURLConnection c=null;
        try{
          c=(HttpURLConnection)new URL(address).openConnection();
          c.setConnectTimeout(8000);c.setReadTimeout(timeoutMs);c.setInstanceFollowRedirects(true);
          c.setRequestProperty("User-Agent","MyTV/1.84 Android TV");c.setRequestProperty("Accept","*/*");
          int code=c.getResponseCode();if(code<200||code>=300)throw new IOException("HTTP "+code);
          try(InputStream in=c.getInputStream()){return new PlaylistFetchResult(address,read(in),null);}
        }catch(Exception e){return new PlaylistFetchResult(address,null,e.getMessage());}
        finally{if(c!=null)c.disconnect();}
      }));
    }
    int added=0,remaining=tasks.size();long deadline=android.os.SystemClock.elapsedRealtime()+Math.max(20000L,timeoutMs+12000L);
    while(remaining>0&&!Thread.currentThread().isInterrupted()){
      long wait=deadline-android.os.SystemClock.elapsedRealtime();if(wait<=0)break;
      try{
        Future<PlaylistFetchResult> done=completion.poll(Math.min(500L,wait),TimeUnit.MILLISECONDS);if(done==null)continue;
        remaining--;PlaylistFetchResult result=done.get();
        if(result.error!=null){if(errors!=null)errors.append(result.address.substring(result.address.lastIndexOf('/')+1)).append(": ").append(result.error).append("; ");continue;}
        if(result.data!=null){synchronized(channels){added+=parse(result.data);}}
      }catch(Exception e){if(errors!=null)errors.append(e.getMessage()).append("; ");}
    }
    for(Future<?> task:tasks)if(!task.isDone())task.cancel(true);
    return added;
  }
  private static class PlaylistFetchResult{
    final String address,data,error;
    PlaylistFetchResult(String a,String d,String e){address=a;data=d;error=e;}
  }
  private void loadChinaChannels(){
    if(chinaLoading){info.setText("国内频道列表正在整理，请稍候…");return;}
    android.content.SharedPreferences cachePrefs=getSharedPreferences("mytv",0);
    // Cache-first: opening CCTV/satellite/local categories must not redownload
    // twelve playlists on every visit. Refresh the catalogue at most every 12h.
    final long now=System.currentTimeMillis();
    final long last=cachePrefs.getLong("china_supplement_last_success",0L);
    final long refreshInterval=12L*60L*60L*1000L;
    if(last>0L&&now-last<refreshInterval){
      info.setText("已使用本地频道缓存 · 下次补源约 "+Math.max(1L,(refreshInterval-(now-last))/3600000L)+" 小时后");
      return;
    }
    chinaLoading=true;info.setText("正在轻量补充国内频道源（已有缓存可继续使用）…");
    worker.execute(()->{
      String[] feeds={
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_cctv.m3u8",
        "https://raw.githubusercontent.com/best-fan/iptv-sources/main/cn_province.m3u8",
        "https://raw.githubusercontent.com/cs3306/IPTV-Sources/main/data/output/iptv_collection.m3u",
        "https://raw.githubusercontent.com/mytv-android/China-TV-Live-M3U8/main/iptv.m3u",
        "https://raw.githubusercontent.com/hujingguang/ChinaIPTV/main/cnTV_AutoUpdate.m3u8",
        "https://iptv-org.github.io/iptv/countries/cn.m3u",
        "https://iptv-cn.github.io/IPTV/countries/cn.m3u",
        "https://m3u.ibert.me/o_s_cn.m3u",
        "https://m3u.ibert.me/o_cn.m3u",
        "https://m3u.ibert.me/cn.m3u",
        "https://m3u.ibert.me/cn_p.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/cn.m3u"
      };
      StringBuilder errors=new StringBuilder();
      int added=fetchAndMergePlaylists(feeds,12000,errors);
      final int total=added;final String err=errors.toString();
      // Keep the previous cache if no new entries were merged; persist only
      // actual additions and avoid a full list rebuild when nothing changed.
      if(total>0)persist();
      if(err.split(";").length<feeds.length){
        cachePrefs.edit().putLong("china_supplement_last_success",System.currentTimeMillis()).apply();
      }
      runOnUiThread(()->{
        if(isFinishing())return;
        if(total>0)refresh();
        chinaLoading=false;
        info.setText("国内频道轻量补充完成：新增 "+total+" 个条目；本地缓存已保留。"+(err.isEmpty()?"":"部分来源暂不可用："+err));
      });
    });
  }
  private void showChoiceDialog(String title,String[] items,DialogInterface.OnClickListener listener){
    ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,items);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setAdapter(adapter,listener).setNegativeButton("返回",null).create();
    dialog.setOnShowListener(d->{
      ListView choices=dialog.getListView();
      if(choices!=null){
        choices.setFocusable(true);
        choices.setFocusableInTouchMode(true);
        choices.setItemsCanFocus(false);
        choices.setChoiceMode(ListView.CHOICE_MODE_NONE);
        choices.setSelection(0);
        choices.post(()->choices.requestFocus());
      }
    });
    dialog.show();
    if(dialog.getWindow()!=null)dialog.getWindow().setLayout((int)(getResources().getDisplayMetrics().widthPixels*0.72),-2);
  }
  private void showCountryDialog(){
    String[] labels={"美国","加拿大","英国","澳大利亚","日本","韩国","法国","德国","意大利","西班牙","葡萄牙","荷兰","比利时","瑞士","奥地利","瑞典","挪威","芬兰","丹麦","爱尔兰","巴西","墨西哥","阿根廷","智利","印度","新加坡","马来西亚","泰国","印度尼西亚","菲律宾","越南","俄罗斯","土耳其","南非","国际频道"};
    String[] codes={"us","ca","gb","au","jp","kr","fr","de","it","es","pt","nl","be","ch","at","se","no","fi","dk","ie","br","mx","ar","cl","in","sg","my","th","id","ph","vn","ru","tr","za","int"};
    showChoiceDialog("选择国家/地区",labels,(d,w)->{
      if(codes[w].equals("us"))showUsStateDialog();
      else if(codes[w].equals("ca"))showSubdivisionDialog("加拿大",new String[]{"安大略","魁北克","不列颠哥伦比亚","阿尔伯塔","曼尼托巴","萨斯喀彻温","新斯科舍","新不伦瑞克","纽芬兰与拉布拉多","爱德华王子岛"},new String[]{"ca-on","ca-qc","ca-bc","ca-ab","ca-mb","ca-sk","ca-ns","ca-nb","ca-nl","ca-pe"});
      else if(codes[w].equals("au"))showSubdivisionDialog("澳大利亚",new String[]{"新南威尔士","维多利亚","昆士兰","西澳大利亚","南澳大利亚","塔斯马尼亚","首都领地","北领地"},new String[]{"au-nsw","au-vic","au-qld","au-wa","au-sa","au-tas","au-act","au-nt"});
      else loadGeoPlaylist(labels[w],"https://iptv-org.github.io/iptv/countries/"+codes[w]+".m3u");
    });
  }
  private void showUsStateDialog(){
    String[] names={"亚利桑那","加利福尼亚","内华达","纽约","新泽西","德克萨斯","佛罗里达","华盛顿州","伊利诺伊","马萨诸塞","夏威夷","科罗拉多","俄勒冈","宾夕法尼亚","佐治亚","北卡罗来纳","密歇根","俄亥俄","弗吉尼亚","犹他","新墨西哥","阿拉斯加"};
    String[] codes={"us-az","us-ca","us-nv","us-ny","us-nj","us-tx","us-fl","us-wa","us-il","us-ma","us-hi","us-co","us-or","us-pa","us-ga","us-nc","us-mi","us-oh","us-va","us-ut","us-nm","us-ak"};
    showSubdivisionDialog("美国州",names,codes);
  }
  private void showSubdivisionDialog(String title,String[] names,String[] codes){
    showChoiceDialog(title+" · 选择州/省",names,(d,w)->showCityPlaylistDialog(title,names[w],codes[w]));
  }
  private void showCityPlaylistDialog(String country,String region,String subdivisionCode){
    String[] data;
    switch(subdivisionCode){
      case "us-az":data=new String[]{"Bullhead City|usifp","Glendale|usgda","Phoenix|usphx","Scottsdale|usstz","Tucson|ustuz","Yuma|usyum"};break;
      case "us-ca":data=new String[]{"Bakersfield|usbfl","Beverly Hills|usbvh","Burbank|usbur","Fresno|usfat","Los Angeles|uslax","Sacramento|ussac","San Diego|ussan","San Francisco|ussfo","San Jose|ussjc","Stockton|ussck"};break;
      case "us-nv":data=new String[]{"Las Vegas|uslas"};break;
      case "us-ny":data=new String[]{"Albany|usalb","New York City|usnyc","Rochester|usroc","Southampton|usssk"};break;
      case "us-nj":data=new String[]{"Newark|usewr","Paterson|uspat","Trenton|usttn"};break;
      case "us-tx":data=new String[]{"Austin|usaus","Dallas|usdal","Houston|ushou","San Antonio|ussat","El Paso|uselp","Fort Worth|usfwt","Waco|usact"};break;
      case "us-fl":data=new String[]{"Jacksonville|usjax","Miami|usmia","Orlando|usorl","Tampa|ustpa","Tallahassee|ustlh","West Palm Beach|uspbi"};break;
      case "us-wa":data=new String[]{"Seattle|ussea","Tacoma|ustiw"};break;
      case "ca-ab":data=new String[]{"Calgary|cacal","Edmonton|caedm"};break;
      case "ca-bc":data=new String[]{"Vancouver|cavan","Victoria|cavic","Langley|calng"};break;
      case "ca-mb":data=new String[]{"Winnipeg|cawnp","Neepawa|canee"};break;
      case "ca-nb":data=new String[]{"Fredericton|cafre","Moncton|camnt"};break;
      case "ca-nl":data=new String[]{"St. John's|casjf"};break;
      case "ca-ns":data=new String[]{"Halifax|cahal"};break;
      case "ca-on":data=new String[]{"Ottawa|caott","Toronto|cator","Windsor|cawnd"};break;
      case "ca-pe":data=new String[]{"Charlottetown|cacha"};break;
      case "ca-qc":data=new String[]{"Montréal|camtr"};break;
      case "au-nsw":data=new String[]{"Sydney|ausyd"};break;
      default:data=new String[0];break;
    }
    String[] choices=new String[data.length+1];choices[0]="整个"+region+"（州/省频道）";
    for(int i=0;i<data.length;i++)choices[i+1]=data[i].split("\\|")[0];
    showChoiceDialog(country+" · "+region+" · 选择城市",choices,(d,w)->{
      if(w==0)loadGeoPlaylist(country+" · "+region,"https://iptv-org.github.io/iptv/subdivisions/"+subdivisionCode+".m3u");
      else{String[] pair=data[w-1].split("\\|");loadGeoPlaylist(country+" · "+region+" · "+pair[0],"https://iptv-org.github.io/iptv/cities/"+pair[1]+".m3u");}
    });
  }
  private void loadGeoPlaylist(String label,String address){
    info.setText("正在载入 "+label+" 频道目录…");
    worker.execute(()->{HttpURLConnection c=null;try{
      c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(45000);c.setInstanceFollowRedirects(true);c.setRequestProperty("User-Agent","MyTV/1.0 Android");
      int code=c.getResponseCode();if(code<200||code>=300)throw new IOException("HTTP "+code);
      String data;try(InputStream in=c.getInputStream()){data=read(in);}
      final HashSet<String> destinationKeys=new HashSet<>();
      synchronized(channels){
        parsingGeoChannelKeys=destinationKeys;
        try{parse(data);}finally{parsingGeoChannelKeys=null;}
      }
      final int matched=destinationKeys.size();
      runOnUiThread(()->{
        activeGeoChannelKeys=new HashSet<>(destinationKeys);
        activeCategory="全部";favoriteMode=false;persist();refresh();
        info.setText(label+"：共匹配 "+matched+" 个目的地频道，当前最多显示 120 个。其他国家和地区频道不会混入。部分频道可能受地区、网络或播出授权限制。");
      });
    }catch(Exception e){runOnUiThread(()->info.setText(label+" 载入失败："+e.getMessage()));}finally{if(c!=null)c.disconnect();}});
  }
  private void loadGlobalChannels(){
    if(globalLoading){info.setText("全球频道列表正在载入，请稍候…");return;}
    globalLoading=true;info.setText("正在连接全球公开频道目录（含国家、地区及合规公开目录）…");
    worker.execute(()->{
      int added=0;StringBuilder errors=new StringBuilder();
      String[] feeds={
        "https://iptv-org.github.io/iptv/index.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/index.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/hk.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/mo.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/tw.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/jp.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/us.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/gb.m3u"
      };
      added=fetchAndMergePlaylists(feeds,22000,errors);
      final int total=added;final String err=errors.toString();
      runOnUiThread(()->{persist();refresh();globalLoading=false;info.setText("全球频道补充完成：新增 "+total+" 个频道条目（已去重并合并备用地址）。地区限制、版权和网络状况可能影响播放。"+(err.isEmpty()?"":"部分目录暂不可用："+err));});
    });
  }
  private void loadRegionChannels(){
    if(regionLoading){info.setText("港澳台频道正在载入，请稍候…");return;}
    regionLoading=true;info.setText("正在载入香港、澳门、台湾公开频道目录…");
    worker.execute(()->{
      int added=0;StringBuilder errors=new StringBuilder();
      String[] feeds={
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/hk.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/mo.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/countries/tw.m3u"
      };
      added=fetchAndMergePlaylists(feeds,22000,errors);
      final int total=added;final String err=errors.toString();
      runOnUiThread(()->{persist();refresh();regionLoading=false;info.setText("港澳台目录载入完成：新增 "+total+" 个条目。部分频道可能因地区或网络限制无法播放。"+(err.isEmpty()?"":"部分目录不可用："+err));});
    });
  }
  private void loadEntertainmentChannels(){
    if(entertainmentLoading){info.setText("全球娱乐频道列表正在载入，请稍候…");return;}
    entertainmentLoading=true;info.setText("正在载入全球娱乐频道（电影、音乐、动画、儿童、喜剧及生活）…");
    worker.execute(()->{
      int added=0;StringBuilder errors=new StringBuilder();
      String[] feeds={
        "https://iptv-org.github.io/iptv/categories/entertainment.m3u",
        "https://iptv-org.github.io/iptv/categories/movies.m3u",
        "https://iptv-org.github.io/iptv/categories/series.m3u",
        "https://iptv-org.github.io/iptv/categories/music.m3u",
        "https://iptv-org.github.io/iptv/categories/kids.m3u",
        "https://iptv-org.github.io/iptv/categories/animation.m3u",
        "https://iptv-org.github.io/iptv/categories/comedy.m3u",
        "https://iptv-org.github.io/iptv/categories/documentary.m3u",
        "https://iptv-org.github.io/iptv/categories/family.m3u",
        "https://iptv-org.github.io/iptv/categories/lifestyle.m3u",
        "https://iptv-org.github.io/iptv/categories/culture.m3u",
        "https://iptv-org.github.io/iptv/languages/zho.m3u",
        "https://cdn.jsdelivr.net/gh/streamline-iptv/iptv-playlists@dist/index.m3u"
      };
      for(String address:feeds){HttpURLConnection c=null;try{
        c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(60000);c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent","MyTV/1.0 Android");c.setRequestProperty("Accept","*/*");
        int code=c.getResponseCode();if(code<200||code>=300)throw new IOException("HTTP "+code);
        String data;try(InputStream in=c.getInputStream()){data=read(in);}
        synchronized(channels){added+=parse(data);}
      }catch(Exception e){errors.append(e.getMessage()).append("; ");}finally{if(c!=null)c.disconnect();}}
      final int total=added;final String err=errors.toString();
      runOnUiThread(()->{persist();refresh();entertainmentLoading=false;info.setText("娱乐频道目录载入完成：新增 "+total+" 个条目，覆盖电影、音乐、动画、儿童、喜剧、生活等类别。已合并重复地址；部分频道可能有地区限制。"+(err.isEmpty()?"":"部分目录不可用："+err));});
    });
  }
  private void urlDialog(){EditText e=new EditText(this);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);e.setHint("https://网站或 /playlist.m3u");e.setText(getSharedPreferences("mytv",0).getString("last_playlist_url",""));e.setSelection(e.getText().length());new AlertDialog.Builder(this).setTitle("输入网站 / 播放列表入口").setMessage("支持可直接访问的 M3U/M3U8 播放列表网址；普通网页需提供实际播放列表或视频地址。").setView(e).setNegativeButton("取消",null).setPositiveButton("导入",(d,w)->{String url=e.getText().toString().trim();getSharedPreferences("mytv",0).edit().putString("last_playlist_url",url).apply();download(url);}).show();}
  private void download(String address){
    if(!address.startsWith("https://")&&!address.startsWith("http://")){toast("网址格式不正确");return;}info.setText("正在下载播放列表…");
    worker.execute(()->{try{HttpURLConnection c=(HttpURLConnection)new URL(address).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(25000);c.setInstanceFollowRedirects(true);c.setRequestProperty("User-Agent","MyTV/1.2 Android");c.setRequestProperty("Accept","*/*");int code=c.getResponseCode();if(code<200||code>=300)throw new IOException("HTTP "+code);try(InputStream in=c.getInputStream()){String data=read(in);runOnUiThread(()->finishImport(data));}finally{c.disconnect();}}catch(Exception e){runOnUiThread(()->info.setText("导入失败："+e.getMessage()));}});
  }
  private String read(InputStream in)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n,total=0;while((n=in.read(buf))!=-1){total+=n;if(total>50*1024*1024)throw new IOException("播放列表超过 50 MB，已停止导入");b.write(buf,0,n);}return b.toString("UTF-8");}
  private void finishImport(String data){int n=parse(data);persist();refresh();info.setText("导入完成，新增 "+n+" 个频道");}
  private int extinfComma(String line){ boolean quoted=false; for(int i=0;i<line.length();i++){ char ch=line.charAt(i); if(ch=='"')quoted=!quoted; else if(ch==','&&!quoted)return i; } return -1; }
  private int parse(String data){
    String name=null,group="",pendingGroup="";int added=0;
    if(data==null)return 0;
    data=data.replace("\uFEFF","").replace("\r\n","\n").replace('\r','\n');
    for(String raw:data.split("\n")){
      String line=raw.trim();
      if(line.isEmpty())continue;
      if(line.startsWith("#EXTGRP:")){pendingGroup=line.substring(8).trim();continue;}
      if(line.startsWith("#EXTINF")){
        int comma=extinfComma(line);
        name=comma>=0?line.substring(comma+1).trim():"";
        java.util.regex.Matcher nm=java.util.regex.Pattern.compile("tvg-name=\"([^\"]+)\"").matcher(line);
        String tvgName=nm.find()?nm.group(1).trim():"";
        if(name.isEmpty())name=tvgName;
        if(name.isEmpty())name="频道 "+(channels.size()+1);
        group=pendingGroup;pendingGroup="";
        java.util.regex.Matcher gm=java.util.regex.Pattern.compile("group-title=\"([^\"]*)\"").matcher(line);
        if(gm.find()&&!gm.group(1).trim().isEmpty())group=gm.group(1).trim();
        continue;
      }
      if(line.startsWith("#"))continue;
      if(line.startsWith("http://")||line.startsWith("https://")){
        if(name==null||name.trim().isEmpty())name="频道 "+(channels.size()+1);
        synchronized(channels){
          if(!channelsByUrl.containsKey(line)){
            String key=identity(name,group,line);Channel same=channelsByIdentity.get(key);
            if(same!=null){if(!same.backups.contains(line)){same.backups.add(line);channelsByUrl.put(line,same);added++;}}
            else{Channel fresh=new Channel(name,line,group);channels.add(fresh);channelsByIdentity.put(key,fresh);channelsByUrl.put(line,fresh);added++;}
          }
        }
        if(parsingGeoChannelKeys!=null){
          Channel scoped=channelsByUrl.get(line);
          if(scoped!=null)parsingGeoChannelKeys.add(scoped.key());
        }
        name=null;group="";
      }
    }
    return added;
  }
  protected void onActivityResult(int req,int result,Intent data){
    super.onActivityResult(req,result,data);
    if(req==10&&result==RESULT_OK&&data!=null){
      Uri u=data.getData();
      worker.execute(()->{try(InputStream in=getContentResolver().openInputStream(u)){
        String content=read(in);runOnUiThread(()->finishImport(content));
      }catch(Exception e){runOnUiThread(()->toast("读取失败"));}});
    }
    if(req==11&&result==RESULT_OK&&data!=null){
      Uri target=data.getData();
      worker.execute(()->{try(OutputStream o=getContentResolver().openOutputStream(target)){
        StringBuilder b=new StringBuilder("#EXTM3U\n");
        synchronized(channels){
          for(Channel c:channels){
            String group=c.group.replace("\"","'");
            String name=c.name.replace("\n"," ").replace("\r"," ").replace("\"","'");
            for(String source:c.backups){
              b.append("#EXTINF:-1 group-title=\"").append(group).append("\",").append(name).append("\n")
                .append(source).append("\n");
            }
          }
        }
        o.write(b.toString().getBytes("UTF-8"));
        runOnUiThread(()->toast("已导出，包含全部备用播放源"));
      }catch(Exception e){runOnUiThread(()->toast("导出失败："+e.getMessage()));}});
    }
  }
  private void exportFile(){Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("*/*");i.putExtra(Intent.EXTRA_TITLE,"mytv.m3u");startActivityForResult(i,11);}
  private void addDialog(){LinearLayout f=new LinearLayout(this);f.setOrientation(1);EditText n=new EditText(this);n.setHint("频道名称");EditText u=new EditText(this);u.setHint("播放网址（http/https，m3u8 等）");f.addView(n);f.addView(u);new AlertDialog.Builder(this).setTitle("添加自建频道").setView(f).setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{String name=n.getText().toString().trim(),url=u.getText().toString().trim();if(!name.isEmpty()&&(url.startsWith("http://")||url.startsWith("https://"))){Channel c=new Channel(name,url,"自建频道");channels.add(c);rebuildChannelIndexes();persist();activeCategory="自建频道";favoriteMode=false;refresh();play(channels.indexOf(c));}else toast("请填写频道名称和有效网址");}).show();}
  private void showFullscreenChannelMenu(){
    if(!fullScreenPlayback||fullscreenMenuPopup!=null&&fullscreenMenuPopup.isShowing())return;
    if(fullscreenAspectMenuItem==null){fullscreenAspectMenuItem=new Button(this);fullscreenAspectMenuItem.setText("画面比例");fullscreenAspectMenuItem.setAllCaps(false);fullscreenAspectMenuItem.setFocusable(true);fullscreenAspectMenuItem.setFocusableInTouchMode(true);styleTvButton(fullscreenAspectMenuItem,Color.rgb(35,55,78));fullscreenAspectMenuItem.setOnClickListener(v->{closeFullscreenChannelMenu();showAspectRatioDialog(video,"live_aspect_mode");});}
    if(fullscreenAspectMenuItem.getParent()==null&&categoryMenuItems!=null)categoryMenuItems.addView(fullscreenAspectMenuItem,0,new LinearLayout.LayoutParams(-1,dp(48)));
    if(categoryPane.getParent()==rootLayout)rootLayout.removeView(categoryPane);
    if(channelPane.getParent()==rootLayout)rootLayout.removeView(channelPane);
    categoryPane.setVisibility(View.VISIBLE);channelPane.setVisibility(View.VISIBLE);
    LinearLayout menu=new LinearLayout(this);menu.setOrientation(0);menu.setBackgroundColor(Color.rgb(8,13,24));
    menu.addView(categoryPane,new LinearLayout.LayoutParams(dp(104),-1));
    menu.addView(channelPane,new LinearLayout.LayoutParams(dp(250),-1));
    int screenWidth=getResources().getDisplayMetrics().widthPixels;
    int menuWidth=Math.min(screenWidth,dp(354));
    fullscreenMenuPopup=new PopupWindow(menu,menuWidth,-1,true);
    // 弹出层只占左侧菜单宽度，背景透明；播放器仍在其后持续显示。
    fullscreenMenuPopup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
    fullscreenMenuPopup.setOutsideTouchable(true);
    fullscreenMenuPopup.setOnDismissListener(()->{
      if(categoryPane.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)categoryPane.getParent()).removeView(categoryPane);
      if(channelPane.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)channelPane.getParent()).removeView(channelPane);
      rootLayout.addView(categoryPane,0,new LinearLayout.LayoutParams(dp(104),-1));
      rootLayout.addView(channelPane,1,new LinearLayout.LayoutParams(dp(250),-1));
      categoryPane.setVisibility(View.GONE);channelPane.setVisibility(View.GONE);
      fullscreenMenuPopup=null;
      if(fullscreenAspectMenuItem!=null&&fullscreenAspectMenuItem.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)fullscreenAspectMenuItem.getParent()).removeView(fullscreenAspectMenuItem);
      if(fullScreenPlayback&&isTouchDevice())showFullscreenControls();else if(fullscreenMenuButton!=null)fullscreenMenuButton.setVisibility(View.GONE);
      if(video!=null&&!isTouchDevice())video.requestFocus();
    });
    fullscreenMenuPopup.showAtLocation(rootLayout,Gravity.LEFT|Gravity.TOP,0,0);
    fullscreenMenuButton.setVisibility(View.GONE);
    // 弹出层挂载后，直接滚动到当前正在播放的频道，并把遥控器焦点放在该行。
    focusSelectedChannelInMenu();
  }
  private boolean isTouchDevice(){
    return getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN);
  }
  private void closeFullscreenChannelMenu(){
    if(fullscreenMenuPopup!=null&&fullscreenMenuPopup.isShowing())fullscreenMenuPopup.dismiss();
  }
  private void enterFullScreenPlayback(){
    if(fullScreenPlayback||rootLayout==null)return;
    fullScreenPlayback=true;
    // 播放期间阻止系统自动熄屏，避免手机锁屏后直播被系统挂起。
    getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    // Keep the actual video surface awake as well as the Activity window. This is
    // useful on phone firmware that applies display timeout aggressively.
    video.setKeepScreenOn(true);
    categoryPane.setVisibility(View.GONE);
    channelPane.setVisibility(View.GONE);
    playbackInfo.setVisibility(View.GONE);
    if(categoryPane.getParent()==rootLayout)rootLayout.removeView(categoryPane);
    if(channelPane.getParent()==rootLayout)rootLayout.removeView(channelPane);
    rootLayout.setPadding(0,0,0,0);
    mainPane.setPadding(0,0,0,0);
    mainPane.setLayoutParams(new LinearLayout.LayoutParams(-1,-1));
    LinearLayout.LayoutParams videoParams=new LinearLayout.LayoutParams(-1,0,1f);
    video.setLayoutParams(videoParams);
    fullscreenMenuButton.setVisibility(View.GONE);
    fullscreenSourceButton.setVisibility(View.GONE);
    fullscreenFavoriteButton.setText(isCurrentLiveFavorite()?"★ 已收藏":"☆ 收藏");
    fullscreenFavoriteButton.setVisibility(View.GONE);
    fullscreenControlsVisible=false;
    updateLiveChannelPresentation();
    if(isTouchDevice())showFullscreenControls();
    getWindow().getDecorView().setSystemUiVisibility(
      View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
      View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|
      View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    video.requestFocus();
  }
  private void exitFullScreenPlayback(){
    if(!fullScreenPlayback||rootLayout==null)return;
    closeFullscreenChannelMenu();
    fullScreenPlayback=false;
    getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if(video!=null)video.setKeepScreenOn(false);
    if(hideFullscreenControls!=null)uiHandler.removeCallbacks(hideFullscreenControls);
    fullscreenControlsVisible=false;
    fullscreenMenuButton.setVisibility(View.GONE);
    fullscreenSourceButton.setVisibility(View.GONE);
    fullscreenFavoriteButton.setVisibility(View.GONE);
    if(categoryPane.getParent()!=rootLayout)rootLayout.addView(categoryPane,0,new LinearLayout.LayoutParams(dp(104),-1));
    if(channelPane.getParent()!=rootLayout)rootLayout.addView(channelPane,1,new LinearLayout.LayoutParams(dp(250),-1));
    categoryPane.setVisibility(View.VISIBLE);
    channelPane.setVisibility(View.VISIBLE);
    playbackInfo.setVisibility(View.VISIBLE);
    if(channelNameOverlay!=null)channelNameOverlay.setVisibility(View.GONE);
    rootLayout.setPadding(dp(10),dp(8),dp(10),dp(8));
    mainPane.setPadding(dp(10),0,0,0);
    mainPane.setLayoutParams(new LinearLayout.LayoutParams(0,-1,1));
    video.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1f));
    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    // Rebuild the list so the currently playing channel keeps its marker and selected tint.
    refresh();
    View restoreFocus=list.getChildAt(0);
    if(selected>=0){
      for(int i=0;i<list.getChildCount();i++){
        View child=list.getChildAt(i);
        if(child.getTag() instanceof Integer && ((Integer)child.getTag())==selected){restoreFocus=child;break;}
      }
    }
    if(restoreFocus!=null){
      final View target=restoreFocus;
      channelScroll.post(()->{
        channelScroll.scrollTo(0,Math.max(0,target.getTop()-dp(72)));
        target.requestFocus();
      });
    }
  }
  private void showFullscreenControls(){
    if(!fullScreenPlayback||!isTouchDevice())return;
    fullscreenControlsVisible=true;
    TextView[] controls={fullscreenMenuButton,fullscreenSourceButton,fullscreenFavoriteButton};
    for(TextView control:controls){control.animate().cancel();control.setVisibility(View.VISIBLE);control.setAlpha(0f);control.animate().alpha(1f).setDuration(180).start();}
    if(hideFullscreenControls!=null)uiHandler.removeCallbacks(hideFullscreenControls);
    hideFullscreenControls=()->hideFullscreenControlsNow();
    uiHandler.postDelayed(hideFullscreenControls,3500);
  }
  private void hideFullscreenControlsNow(){
    if(!fullScreenPlayback)return;
    fullscreenControlsVisible=false;
    TextView[] controls={fullscreenMenuButton,fullscreenSourceButton,fullscreenFavoriteButton};
    for(TextView control:controls){control.animate().cancel();control.animate().alpha(0f).setDuration(220).withEndAction(()->{if(!fullscreenControlsVisible&&fullScreenPlayback)control.setVisibility(View.GONE);}).start();}
    if(hideFullscreenControls!=null)uiHandler.removeCallbacks(hideFullscreenControls);
  }
  private boolean isCurrentLiveFavorite(){return selected>=0&&selected<channels.size()&&favorites.contains(channels.get(selected).key());}
  private void toggleCurrentLiveFavorite(){
    if(selected<0||selected>=channels.size()){toast("请先选择频道");return;}
    Channel c=channels.get(selected);
    if(favorites.contains(c.key())){favorites.remove(c.key());toast("已取消收藏："+c.name);}
    else{favorites.add(c.key());toast("已加入收藏："+c.name);}
    persist();
    if(fullscreenFavoriteButton!=null)fullscreenFavoriteButton.setText(isCurrentLiveFavorite()?"★ 已收藏":"☆ 收藏");
    if(fullScreenPlayback&&isTouchDevice())showFullscreenControls();
  }
  private void showAspectRatioDialog(PlayerView target,String preferenceKey){
    if(target==null)return;
    String[] choices={"完整显示（保留比例）","铺满屏幕（边缘可能裁切）","拉伸全屏（可能变形）"};
    int saved=getSharedPreferences("mytv",0).getInt(preferenceKey,0);
    saved=Math.max(0,Math.min(2,saved));
    showHoverChoiceDialog("画面比例",choices,"取消",saved,which->{
      int mode=which==1?androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM:
        which==2?androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL:
        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
      target.setResizeMode(mode);
      getSharedPreferences("mytv",0).edit().putInt(preferenceKey,which).apply();
      if(fullScreenPlayback&&isTouchDevice())showFullscreenControls();
    });
  }
  private void showLivePlaybackActions(){
    if(selected<0||selected>=channels.size()){toast("请先选择频道");return;}
    Channel c=channels.get(selected);
    boolean saved=favorites.contains(c.key());
    String[] actions={saved?"取消收藏当前频道":"收藏当前频道","选择播放源","打开频道列表"};
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(c.name+" · 播放操作")
      .setItems(actions,(d,which)->{
        d.dismiss();
        uiHandler.post(()->{
          if(which==0)toggleCurrentLiveFavorite();
          else if(which==1)showSourcePicker();
          else if(which==2)showFullscreenChannelMenu();
        });
      }).setNegativeButton("关闭",null).create();
    fullscreenRemoteDialogOpen=true;
    dialog.setOnDismissListener(d->fullscreenRemoteDialogOpen=false);
    dialog.show();
  }
  // 全屏播放时的遥控器快捷键；频道菜单打开后，方向键和确认键交给菜单控件。
  @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(fullScreenPlayback&&event.getKeyCode()==KeyEvent.KEYCODE_BACK){if(event.getAction()==KeyEvent.ACTION_DOWN){if(fullscreenMenuPopup!=null&&fullscreenMenuPopup.isShowing())closeFullscreenChannelMenu();else exitFullScreenPlayback();}return true;}
    if(fullScreenPlayback&&!fullscreenRemoteDialogOpen&&(fullscreenMenuPopup==null||!fullscreenMenuPopup.isShowing())){
      int key=event.getKeyCode();
      if(key==KeyEvent.KEYCODE_MENU||key==KeyEvent.KEYCODE_SETTINGS){
        if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)showLivePlaybackActions();
        return true;
      }
      boolean ok=key==KeyEvent.KEYCODE_DPAD_CENTER
          ||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_NUMPAD_ENTER;
      boolean channelUp=key==KeyEvent.KEYCODE_CHANNEL_UP;
      boolean channelDown=key==KeyEvent.KEYCODE_CHANNEL_DOWN;
      boolean direction=key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN
          ||key==KeyEvent.KEYCODE_DPAD_LEFT||key==KeyEvent.KEYCODE_DPAD_RIGHT;
      if(ok||direction||channelUp||channelDown){
        if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){
          if(ok)showFullscreenChannelMenu();
          else if(key==KeyEvent.KEYCODE_DPAD_UP||channelUp)stepChannel(-1);
          else if(key==KeyEvent.KEYCODE_DPAD_DOWN||channelDown)stepChannel(1);
          else if(key==KeyEvent.KEYCODE_DPAD_LEFT)stepSource(-1);
          else if(key==KeyEvent.KEYCODE_DPAD_RIGHT)stepSource(1);
        }
        return true;
      }
    }
    if(fullScreenPlayback&&!fullscreenRemoteDialogOpen&&(fullscreenMenuPopup==null||!fullscreenMenuPopup.isShowing())
        &&video!=null&&video.dispatchKeyEvent(event))return true;
    return super.dispatchKeyEvent(event);
  }
  private ArrayList<Integer> currentRemoteChannelOrder(){
    ArrayList<Integer> order=new ArrayList<>();
    String q=search==null?"":search.getText().toString().trim().toLowerCase(Locale.ROOT);
    synchronized(channels){
      for(int i=0;i<channels.size();i++){
        Channel c=channels.get(i);
        if(favoriteMode&&!favorites.contains(c.key()))continue;
        if(!activeCategory.equals("全部")&&!activeCategory.equals("收藏")&&!categoryMatch(c,activeCategory))continue;
        if(!c.name.toLowerCase(Locale.ROOT).contains(q)&&!c.group.toLowerCase(Locale.ROOT).contains(q)
            &&!displayChannelName(c.name).toLowerCase(Locale.ROOT).contains(q))continue;
        order.add(i);
      }
      if(activeCategory.equals("央视")){
        order.sort((x,y)->{
          Channel cx=channels.get(x),cy=channels.get(y);
          int ox=cctvSortOrder(cx),oy=cctvSortOrder(cy);
          if(ox!=oy)return Integer.compare(ox,oy);
          return displayChannelName(cx.name).compareTo(displayChannelName(cy.name));
        });
      }
    }
    return order;
  }
  private void stepChannel(int delta){
    ArrayList<Integer> order=currentRemoteChannelOrder();
    if(order.isEmpty()){toast("当前栏目没有可切换的频道");return;}
    int current=order.indexOf(selected);
    int nextPosition=current<0?(delta>0?0:order.size()-1):SourceSelectionPolicy.wrapIndex(current+delta,order.size());
    play(order.get(nextPosition));
    showChannelZapOverlay();
  }
  private void showChannelZapOverlay(){
    if(selected<0||selected>=channels.size())return;
    showChannelZapMessage(channels.get(selected).name);
  }
  private void showChannelZapMessage(String message){
    if(channelZapOverlay==null)return;
    if(hideChannelZapOverlay!=null)uiHandler.removeCallbacks(hideChannelZapOverlay);
    channelZapOverlay.setText(message);
    channelZapOverlay.setGravity(Gravity.CENTER);
    channelZapOverlay.setVisibility(View.VISIBLE);
    hideChannelZapOverlay=()->{if(channelZapOverlay!=null)channelZapOverlay.setVisibility(View.GONE);hideChannelZapOverlay=null;};
    uiHandler.postDelayed(hideChannelZapOverlay,1800L);
  }
  private boolean isSourceBlocked(String url){
    if(url==null||url.isEmpty())return false;
    return getSharedPreferences("mytv",0).getStringSet("blocked_ad_sources",new HashSet<>()).contains(url);
  }
  private boolean blockSource(String url){
    if(url==null||url.isEmpty())return false;
    android.content.SharedPreferences p=getSharedPreferences("mytv",0);
    HashSet<String> blocked=new HashSet<>(p.getStringSet("blocked_ad_sources",new HashSet<>()));
    boolean added=blocked.add(url);
    p.edit().putStringSet("blocked_ad_sources",blocked).apply();
    return added;
  }
  private void showSourcePicker(){
    if(selected<0||selected>=channels.size()){toast("请先选择频道");return;}
    Channel c=channels.get(selected);
    if(c.backups==null||c.backups.isEmpty()){toast("当前频道没有可用播放源");return;}
    // Re-rank whenever the picker opens so the latest playback results are reflected.
    // The sorter preserves the currently playing URL and only persists a real order change.
    sortSourcesByObservedQuality(c);
    ArrayList<String> labels=new ArrayList<>();
    ArrayList<Integer> indexes=new ArrayList<>();
    for(int i=0;i<c.backups.size();i++){
      String url=c.backups.get(i);
      boolean blocked=isSourceBlocked(url);
      labels.add("播放源 "+(i+1)+(i==c.activeSource?"（当前）":"")+(i==0?" · 主源":" · 备用源")+(blocked?" · 已屏蔽（点此恢复）":""));
      indexes.add(i);
    }
    labels.add("屏蔽当前播放源（广告、错台或异常内容）");
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle(c.name+" · 选择播放源")
      .setItems(labels.toArray(new String[0]),(d,which)->{
        if(which==indexes.size()){
          String bad=currentSourceUrl();
          if(bad.isEmpty()){toast("当前播放源地址为空");return;}
          blockSource(bad);
          int next=findNextUnblockedSource(c,c.activeSource,1);
          if(next>=0){c.activeSource=next;automaticSwitchCount=0;sameSourceRecoveryCount=0;manualSourceSwitch=true;persist();toast("已屏蔽此源，正在切换到其他源");startCurrentSource();}
          else{persist();setSourceUpdatePlaybackActive(false);toast("已屏蔽此源，但本频道没有其他未屏蔽源");}
          return;
        }
        int index=indexes.get(which);
        String url=c.backups.get(index);
        if(isSourceBlocked(url)){
          android.content.SharedPreferences p=getSharedPreferences("mytv",0);
          HashSet<String> blocked=new HashSet<>(p.getStringSet("blocked_ad_sources",new HashSet<>()));
          blocked.remove(url);p.edit().putStringSet("blocked_ad_sources",blocked).apply();
          toast("已恢复该播放源");
        }
        c.activeSource=index;automaticSwitchCount=0;sameSourceRecoveryCount=0;manualSourceSwitch=true;persist();startCurrentSource();
      }).setNegativeButton("取消",null).create();
    if(fullScreenPlayback){
      fullscreenRemoteDialogOpen=true;
      dialog.setOnDismissListener(d->fullscreenRemoteDialogOpen=false);
    }
    dialog.show();
  }
  private int findNextUnblockedSource(Channel c,int from,int direction){
    if(c==null||c.backups==null||c.backups.size()<2)return -1;
    // Manual selection remains unrestricted except for sources explicitly blocked by the user.
    for(int step=1;step<c.backups.size();step++){
      int ix=(from+direction*step)%c.backups.size();
      if(ix<0)ix+=c.backups.size();
      if(!isSourceBlocked(c.backups.get(ix)))return ix;
    }
    return -1;
  }
  private int findNextAutomaticSource(Channel c,int from){
    if(c==null||c.backups==null)return -1;
    HashSet<String> blocked=new HashSet<>();
    HashSet<String> coolingDown=new HashSet<>();
    for(String url:c.backups){
      if(isSourceBlocked(url))blocked.add(url);
      else if(SourceMemoryStore.isCoolingDown(this,url))coolingDown.add(url);
    }
    return SourceSelectionPolicy.findNext(c.backups,from,blocked,coolingDown);
  }
  private void stepSource(int delta){
    if(selected<0||selected>=channels.size()){toast("请先选择频道");return;}
    Channel c=channels.get(selected);
    if(c.backups.size()<2){toast("当前频道只有 1 个播放源");return;}
    int next=findNextUnblockedSource(c,c.activeSource,delta>=0?1:-1);
    if(next<0){toast("本频道备用源都已被屏蔽，请在换源菜单中恢复");return;}
    c.activeSource=next;
    automaticSwitchCount=0;
    sameSourceRecoveryCount=0;
    manualSourceSwitch=true;
    startCurrentSource();
    showChannelZapMessage(c.name+"\n正在尝试第 "+(c.activeSource+1)+" / "+c.backups.size()+" 个源");
  }
  private boolean isInsideView(View child,View parent){
    View current=child;
    while(current!=null){
      if(current==parent)return true;
      android.view.ViewParent p=current.getParent();
      current=p instanceof View?(View)p:null;
    }
    return false;
  }
  private void focusActiveLeftMenuItem(){
    if(categoryMenuItems==null)return;
    String wanted=activeCategory==null?"全部":activeCategory;
    for(int i=0;i<categoryMenuItems.getChildCount();i++){
      View item=categoryMenuItems.getChildAt(i);
      if(item instanceof Button&&wanted.contentEquals(((Button)item).getText())){
        item.requestFocus();
        item.setFocusableInTouchMode(true);
        return;
      }
    }
    if(categoryMenuItems.getChildCount()>0)categoryMenuItems.getChildAt(0).requestFocus();
  }
  @Override public void onBackPressed(){
    if(fullscreenMenuPopup!=null&&fullscreenMenuPopup.isShowing()){closeFullscreenChannelMenu();return;}
    if(fullScreenPlayback){exitFullScreenPlayback();return;}
    // First Back from the channel pane returns focus to the left category menu.
    // A second Back while already in that menu exits the app as expected.
    View focused=rootLayout==null?null:rootLayout.findFocus();
    if(categoryPane!=null&&!isInsideView(focused,categoryPane)){
      focusActiveLeftMenuItem();
      return;
    }
    super.onBackPressed();
  }

  // Keep a small, user-shareable live diagnostic trail. Query strings and full
  // stream URLs are deliberately excluded so signed URLs/tokens are not exposed.
  private String safeDiagnosticDetail(String value){
    if(value==null)return "";
    String clean=value.replaceAll("(?i)https?://\\S+","[URL]");
    clean=clean.replaceAll("[\\r\\n\\t]+"," ");
    return clean.length()>260?clean.substring(0,260):clean;
  }
  private void saveLiveDiagnostic(String stage,String detail){
    String line=java.text.DateFormat.getTimeInstance(java.text.DateFormat.MEDIUM,Locale.getDefault()).format(new Date())
        +" | "+stage+" | "+safeDiagnosticDetail(detail);
    android.util.Log.w("MyTVLiveDiag",line);
    try{
      android.content.SharedPreferences p=getSharedPreferences("mytv",0);
      String old=p.getString("live_diagnostics_v1","");
      ArrayList<String> entries=new ArrayList<>();
      if(old!=null&&!old.isEmpty())entries.addAll(Arrays.asList(old.split("\n")));
      entries.add(line);
      while(entries.size()>30)entries.remove(0);
      p.edit().putString("live_diagnostics_v1",android.text.TextUtils.join("\n",entries)).apply();
    }catch(Exception ignored){}
  }
  private void recordDecoderInventoryOnce(){
    if(decoderInventoryRecorded)return;
    decoderInventoryRecorded=true;
    // Codec enumeration may query vendor media services; never block the TV
    // player's first frame or the main/UI thread on this diagnostic task.
    Thread inventoryThread=new Thread(()->{
      try{
        for(String capability:DeviceCodecCapabilityInspector.describeDecoderInventory()){
          saveLiveDiagnostic("DECODER_INVENTORY",capability);
        }
        saveLiveDiagnostic("DECODER_NOTE","设备声明的解码器不代表所有配置均可播放，仍需实测编码、Profile、Level、分辨率和帧率");
      }catch(RuntimeException error){
        saveLiveDiagnostic("DECODER_INVENTORY_ERROR",error.getClass().getSimpleName());
      }
    },"MyTV-CodecInventory");
    inventoryThread.setDaemon(true);
    inventoryThread.start();
  }
  private void showLiveDiagnostics(){
    String details=getSharedPreferences("mytv",0).getString("live_diagnostics_v1","暂无直播诊断记录。请打开一个直播频道并等待自动检测。");
    new AlertDialog.Builder(this).setTitle("直播诊断记录")
        .setMessage(details+"\n\n提示：点击“复制”后可把记录发给我；记录不包含完整播放地址。")
        .setPositiveButton("复制记录",(d,w)->{
          android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
          if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("我的电视直播诊断",details));toast("诊断记录已复制");}
        }).setNegativeButton("关闭",null).show();
  }

  private int automaticSwitchCount=0;
  // A complete source failure advances through channels at most once per manual play.
  private int automaticChannelSwitchCount=0;
  private Runnable bufferingFallback;
  private Runnable playbackWatchdog;
  private long watchdogLastPosition=-1L;
  private long watchdogLastAdvanceAt=0L;
  // Updated from the decoder playback thread whenever a video frame is about to render.
  private volatile long lastVideoFrameAt=0L;
  private volatile boolean videoFrameMonitoringActive=false;
  private volatile boolean hasReceivedVideoFrame=false;
  // One same-source recovery per selected channel before moving to its backup.
  private int sameSourceRecoveryCount=0;
  // A stale HLS live-window position gets one in-place recovery before source failover.
  private boolean liveWindowRecoveryAttempted=false;
  private long sourceAttemptStartedAt=0L;
  private long sourceReadyAt=0L;
  private boolean resumePlaybackOnStart=false;
  private boolean sourceReadyRecorded=false;
  private boolean sourceStableRecorded=false;
  private volatile boolean sourceFirstFrameRecorded=false;
  private volatile boolean sourceFirstLoadCompleted=false;
  private boolean sourceFailureRecorded=false;
  private boolean sourceWasBuffering=false;
  private boolean audioTrackPresent=false;
  private boolean audioTrackSupported=false;
  private boolean audioTrackSelected=false;
  private boolean audioPositionAdvancing=false;
  private boolean videoTrackPresent=false;
  private boolean videoTrackSupported=false;
  private boolean videoTrackSelected=false;
  private Runnable audioTrackCheck;
  private void cancelAudioTrackCheck(){
    if(audioTrackCheck!=null){uiHandler.removeCallbacks(audioTrackCheck);audioTrackCheck=null;}
  }
  private void scheduleAudioTrackCheck(){
    cancelAudioTrackCheck();
    if(player==null||player.getPlaybackState()!=Player.STATE_READY)return;
    final String expectedMediaId=currentMediaId;
    final int expectedChannel=selected;
    audioTrackCheck=()->{
      audioTrackCheck=null;
      if(player==null||selected!=expectedChannel||!currentMediaId.equals(expectedMediaId)
          ||player.getPlaybackState()!=Player.STATE_READY)return;
      boolean missingAudio=!audioTrackPresent||!audioTrackSupported||!audioTrackSelected||!audioPositionAdvancing;
      boolean missingVideo=!videoTrackPresent||!videoTrackSupported||!videoTrackSelected;
      if(TrackHealthPolicy.shouldFailoverForTrackHealth(missingAudio,missingVideo)){
        recordCurrentSourceFailure();
        String reason=missingAudio?"音视频轨道均不可用":"没有可用视频轨道";
        advanceToNextSourceAutomatically("检测到当前源"+reason);
      }else if(missingAudio){
        // Audio-only failure must not discard a source whose video is rendering.
        // Keep the warning for diagnosis, but let the viewer continue watching.
        saveLiveDiagnostic("AUDIO_TRACK_WARNING",
            "video output is available; audio track/output is missing or not advancing");
      }
    };
    uiHandler.postDelayed(audioTrackCheck,12000L);
  }
  private void cancelPlaybackWatchdog(){
    if(playbackWatchdog!=null){uiHandler.removeCallbacks(playbackWatchdog);playbackWatchdog=null;}
  }
  private void schedulePlaybackWatchdog(){
    cancelPlaybackWatchdog();
    if(player==null||player.getPlaybackState()!=Player.STATE_READY||!player.getPlayWhenReady())return;
    final String expectedMediaId=currentMediaId;
    final int expectedChannel=selected;
    playbackWatchdog=()->{
      playbackWatchdog=null;
      if(player==null||selected!=expectedChannel||!currentMediaId.equals(expectedMediaId))return;
      if(!player.getPlayWhenReady())return;
      int state=player.getPlaybackState();
      // 缓冲由独立计时器处理；READY 但没有真正推进时间轴也必须继续监测。
      if(state==Player.STATE_BUFFERING){if(bufferingFallback==null)scheduleBufferingFallback();return;}
      if(state!=Player.STATE_READY)return;
      long now=android.os.SystemClock.elapsedRealtime();
      long position=player.getCurrentPosition();
      if(watchdogLastPosition<0||position>watchdogLastPosition+250){
        watchdogLastPosition=position;
        watchdogLastAdvanceAt=now;
      }else if(PlaybackRecoveryPolicy.isTimelineStalled(now,watchdogLastAdvanceAt,45000L)){
        recoverFromSilentFreeze("播放时间轴连续 45 秒没有推进");
        return;
      }
      // A live source can leave ExoPlayer in READY while its audio/video output has
      // silently stopped. Monitor actual video-frame callbacks, not only position.
      // Monitor as soon as a video track is selected. Requiring
      // videoFrameMonitoringActive here would make the first-frame timeout
      // unreachable, because that flag is set only by the first frame callback.
      if(PlaybackRecoveryPolicy.isVideoOutputStalled(videoTrackSelected,hasReceivedVideoFrame,
          sourceReadyAt,lastVideoFrameAt,now,20000L)){
        recoverFromSilentFreeze(hasReceivedVideoFrame
            ?"检测到视频帧连续 20 秒没有输出"
            :"播放器已连接，但 20 秒内没有输出视频画面");
        return;
      }
      // After two minutes of uninterrupted playback, replenish the failover budget.
      // A source that was healthy for a long time should not consume the startup retry budget forever.
      if(!sourceStableRecorded&&sourceReadyAt>0L&&now-sourceReadyAt>=30000L
          &&now-watchdogLastAdvanceAt<15000L){
        sourceStableRecorded=true;
        recordSourceMetric(currentSourceUrl(),"stable",0L);
      }
      if(sourceReadyAt>0L && now-sourceReadyAt>=120000L){
        automaticSwitchCount=0;
        automaticChannelSwitchCount=0;
        sameSourceRecoveryCount=0;
        sourceReadyAt=now;
      }
      schedulePlaybackWatchdog();
    };
    uiHandler.postDelayed(playbackWatchdog,10000L);
  }
  private void recoverFromSilentFreeze(String reason){
    if(sameSourceRecoveryCount<1){
      sameSourceRecoveryCount++;
      info.setText(reason+"，正在重新连接当前频道…");
      startCurrentSource();
    }else{
      sameSourceRecoveryCount=0;
      advanceToNextSourceAutomatically(reason+"，当前源重连无效");
    }
  }
  // A given live stream may report error, buffering timeout and ENDED almost together.
  // Only allow one automatic failover for each playback generation.
  private String lastAutoFailoverMediaId="";
  private void releaseLivePlayerSafely(){
    ExoPlayer old=player;
    player=null;
    if(old!=null){
      try{old.setPlayWhenReady(false);old.pause();}catch(RuntimeException ignored){}
    }
    if(video!=null){try{video.setPlayer(null);}catch(RuntimeException ignored){}}
    if(old!=null){
      try{old.stop();old.clearMediaItems();}catch(RuntimeException ignored){}
      try{old.release();}catch(RuntimeException ignored){}
    }
  }
  private void cancelBufferingFallback(){
    if(bufferingFallback!=null){uiHandler.removeCallbacks(bufferingFallback);bufferingFallback=null;}
  }
  private void scheduleBufferingFallback(){
    cancelBufferingFallback();
    int configured=getSharedPreferences("mytv",0).getInt("buffer_switch_seconds",12);
    if(configured<=0)return;
    // Keep first startup bounded, but make failover attempts deliberately faster.
    // A source that has already failed should not make the viewer wait another 20-30s.
    int seconds=BufferingFailoverPolicy.timeoutSeconds(
        sourceReadyRecorded,automaticSwitchCount,configured);
    final String expectedMediaId=currentMediaId;
    final int expectedChannel=selected;
    bufferingFallback=()->{
      bufferingFallback=null;
      if(player!=null&&selected==expectedChannel&&currentMediaId.equals(expectedMediaId)
          &&player.getPlaybackState()==Player.STATE_BUFFERING){
        saveLiveDiagnostic("BUFFER_TIMEOUT","still buffering after "+seconds+"s");
        advanceToNextSourceAutomatically("连续缓冲超过 "+seconds+" 秒");
      }
    };
    uiHandler.postDelayed(bufferingFallback,seconds*1000L);
  }
  private void advanceToNextSourceAutomatically(String reason){
    if(selected<0||selected>=channels.size())return;
    String failedMediaId=currentMediaId;
    if(failedMediaId.isEmpty()||failedMediaId.equals(lastAutoFailoverMediaId))return;
    // Every automatic failover path (buffer timeout, silent freeze, ended stream,
    // track failure or player error) must update the same failure memory. Some
    // paths arrive here without passing through onPlayerError.
    recordCurrentSourceFailure();
    lastAutoFailoverMediaId=failedMediaId;
    cancelBufferingFallback();
    cancelPlaybackWatchdog();
    if(selected<0||selected>=channels.size())return;
    Channel c=channels.get(selected);
    if(c.backups.size()<2){
      advanceToNextChannelAutomatically(reason+"；本频道没有可用备用源");
      return;
    }
    if(automaticSwitchCount>=c.backups.size()-1){
      advanceToNextChannelAutomatically(reason+"；本频道备用源已全部尝试");
      return;
    }
    int next=findNextAutomaticSource(c,c.activeSource);
    if(next<0){
      advanceToNextChannelAutomatically(reason+"；本频道其余源均已屏蔽或尝试");
      return;
    }
    automaticSwitchCount++;
    c.activeSource=next;
    info.setText(reason+"，正在自动切换备用源 "+(c.activeSource+1)+"/"+c.backups.size());
    startCurrentSource();
  }
  private void advanceToNextChannelAutomatically(String reason){
    if(selected<0||selected>=channels.size()||channels.isEmpty())return;
    cancelBufferingFallback();
    cancelPlaybackWatchdog();
    if(channels.size()<=1||automaticChannelSwitchCount>=channels.size()-1){
      setSourceUpdatePlaybackActive(false);
      info.setText(reason+"；已检查完本轮频道，没有可确认可播放的频道，请手动选择");
      return;
    }
    int next=(selected+1)%channels.size();
    automaticChannelSwitchCount++;
    automaticSwitchCount=0;
    sameSourceRecoveryCount=0;
    manualSourceSwitch=false;
    selected=next;
    updateLiveChannelPresentation();
    Channel target=channels.get(selected);
    if(target.activeSource<0||target.activeSource>=target.backups.size())target.activeSource=0;
    info.setText(reason+"，自动切换到下一频道："+target.name);
    startCurrentSource();
  }
  private void play(int ix){
    if(ix<0||ix>=channels.size())return;
    automaticSwitchCount=0;
    automaticChannelSwitchCount=0;
    sameSourceRecoveryCount=0;
    manualSourceSwitch=false;
    selected=ix;
    updateLiveChannelPresentation();
    if(fullscreenFavoriteButton!=null)fullscreenFavoriteButton.setText(isCurrentLiveFavorite()?"★ 已收藏":"☆ 收藏");
    sortSourcesByObservedQuality(channels.get(ix));
    // A newly selected channel always starts at its highest-ranked current source.
    // Manual source changes continue to use startCurrentSource() directly.
    channels.get(ix).activeSource=0;
    startCurrentSource();
  }
  private void startCurrentSource(){
    if(selected<0||selected>=channels.size())return;
    setSourceUpdatePlaybackActive(true);
    closeFullscreenChannelMenu();
    enterFullScreenPlayback();
    Channel c=channels.get(selected);
    if(c.activeSource<0||c.activeSource>=c.backups.size())c.activeSource=0;
    cancelBufferingFallback();
    cancelPlaybackWatchdog();
    cancelAudioTrackCheck();
    audioTrackPresent=false;audioTrackSupported=false;audioTrackSelected=false;audioPositionAdvancing=false;videoTrackPresent=false;videoTrackSupported=false;videoTrackSelected=false;
    watchdogLastPosition=-1L;
    watchdogLastAdvanceAt=android.os.SystemClock.elapsedRealtime();
    sourceAttemptStartedAt=android.os.SystemClock.elapsedRealtime();
    sourceReadyAt=0L;
    lastVideoFrameAt=0L;
    hasReceivedVideoFrame=false;
    videoFrameMonitoringActive=false;
    sourceReadyRecorded=false;
    sourceStableRecorded=false;
    sourceFirstFrameRecorded=false;
    sourceFirstLoadCompleted=false;
    sourceFailureRecorded=false;
    liveWindowRecoveryAttempted=false;
    sourceWasBuffering=false;
    recordSourceMetric(c.backups.get(c.activeSource),"attempt",0L);
    saveLastChannel();
    final long generation=++playbackGeneration;
    currentMediaId=generation+":"+selected+":"+c.activeSource;
    info.setText("正在尝试："+c.name+"（源 "+(c.activeSource+1)+"/"+c.backups.size()+"）");
    updateLiveChannelPresentation();
    saveLiveDiagnostic("SOURCE_START","channel="+c.name+" sourceIndex="+(c.activeSource+1)+" total="+c.backups.size());
    try{
    if(player==null){
      recordDecoderInventoryOnce();
      player=PlaybackPlayerFactory.createLivePlayer(this,isDecoderFallbackEnabled());
      video.setPlayer(player);
      // Avoid per-frame reflection callbacks on older TV firmware; the playback
      // watchdog below monitors the player timeline without touching codec callbacks.
      final ExoPlayer listenerOwner=player;
      player.addAnalyticsListener(new AnalyticsListener(){
        @Override public void onLoadError(AnalyticsListener.EventTime eventTime,LoadEventInfo loadEventInfo,MediaLoadData mediaLoadData,IOException error,boolean wasCanceled){
          if(listenerOwner!=MainActivity.this.player)return;
          String detail="uriHost="+(loadEventInfo==null||loadEventInfo.uri==null?"?":String.valueOf(loadEventInfo.uri.getHost()))
              +" bytes="+(loadEventInfo==null?0:loadEventInfo.bytesLoaded)
              +" canceled="+wasCanceled+" exception="+error.getClass().getSimpleName()+": "+error.getMessage();
          if(error instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException){
            androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException http=(androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)error;
            detail+=" HTTP="+http.responseCode;
          }
          saveLiveDiagnostic("LOAD_ERROR",detail);
        }
        @Override public void onLoadCompleted(AnalyticsListener.EventTime eventTime,LoadEventInfo loadEventInfo,MediaLoadData mediaLoadData){
          if(listenerOwner==MainActivity.this.player&&loadEventInfo!=null&&!sourceFirstLoadCompleted){
            sourceFirstLoadCompleted=true;
            saveLiveDiagnostic("LOAD_FIRST_OK","uriHost="+(loadEventInfo.uri==null?"?":String.valueOf(loadEventInfo.uri.getHost()))+" bytes="+loadEventInfo.bytesLoaded);
          }
        }
        @Override public void onAudioPositionAdvancing(AnalyticsListener.EventTime eventTime,long playoutStartSystemTimeMs){
          if(listenerOwner==MainActivity.this.player)audioPositionAdvancing=true;
        }
        @Override public void onRenderedFirstFrame(AnalyticsListener.EventTime eventTime,Object output,long renderTimeMs){
          if(listenerOwner!=MainActivity.this.player||sourceFirstFrameRecorded)return;
          MediaItem renderedItem=listenerOwner.getCurrentMediaItem();
          if(renderedItem==null||!currentMediaId.equals(renderedItem.mediaId))return;
          // Only count a frame after Media3 confirms it was rendered to the output.
          // Frame-metadata callbacks are retained separately for the stall watchdog.
          sourceFirstFrameRecorded=true;
          String renderedUrl=currentSourceUrl();
          recordSourceMetric(renderedUrl,"firstFrame",
              android.os.SystemClock.elapsedRealtime()-sourceAttemptStartedAt);
          if(selected>=0&&selected<channels.size()){
            Channel renderedChannel=channels.get(selected);
            SourceMemoryStore.saveLastGood(MainActivity.this,
                SourceMemoryStore.channelKey(renderedChannel.name,renderedChannel.group,renderedChannel.url),
                renderedUrl);
          }
        }
        @Override public void onAudioCodecError(AnalyticsListener.EventTime eventTime,Exception error){
          // Codec callbacks can be recoverable. Record diagnostics, but let Player.Listener
          // and the sustained-output watchdog decide whether the source actually failed.
          if(listenerOwner==MainActivity.this.player)
            recordSourceMetric(currentSourceUrl(),"audioCodecError",0L);
        }
        @Override public void onAudioSinkError(AnalyticsListener.EventTime eventTime,Exception error){
          // A single sink warning is not proof of a dead stream; avoid premature failover.
          if(listenerOwner==MainActivity.this.player)
            recordSourceMetric(currentSourceUrl(),"audioSinkError",0L);
        }
        @Override public void onVideoCodecError(AnalyticsListener.EventTime eventTime,Exception error){
          // Keep video decoder diagnostics separate from confirmed source failures.
          if(listenerOwner==MainActivity.this.player)
            recordSourceMetric(currentSourceUrl(),"videoCodecError",0L);
        }
      });
      // Real decoded-frame callbacks: the old watchdog fields existed but were never
      // activated, so READY could be mistaken for visible video on silent/black streams.
      player.setVideoFrameMetadataListener((presentationTimeUs,releaseTimeNs,format,mediaFormat)->{
        // Media3 invokes this callback on ExoPlayer:Playback, not the UI thread.
        // Do not call getCurrentMediaItem() or any other player API here.
        if(listenerOwner!=MainActivity.this.player)return;
        long frameAt=android.os.SystemClock.elapsedRealtime();
        lastVideoFrameAt=frameAt;
        hasReceivedVideoFrame=true;
        videoFrameMonitoringActive=true;
      });
      player.addListener(new Player.Listener(){
        public void onTracksChanged(Tracks tracks){
          if(listenerOwner!=MainActivity.this.player)return;
          boolean audioPresent=false,audioSupported=false,audioSelected=false,videoPresent=false,videoSupported=false,videoSelected=false;
          for(Tracks.Group group:tracks.getGroups()){
            if(group.getType()==C.TRACK_TYPE_AUDIO){
              audioPresent=true;
              if(group.isSupported())audioSupported=true;
              if(group.isSelected())audioSelected=true;
            }else if(group.getType()==C.TRACK_TYPE_VIDEO){
              videoPresent=true;
              if(group.isSupported())videoSupported=true;
              if(group.isSelected())videoSelected=true;
            }
          }
          audioTrackPresent=audioPresent;
          audioTrackSupported=audioSupported;
          audioTrackSelected=audioSelected;
          videoTrackPresent=videoPresent;
          videoTrackSupported=videoSupported;
          videoTrackSelected=videoSelected;
          // Start first-frame monitoring as soon as a video track is selected,
          // not only after the first frame arrives; this catches black/no-frame streams.
          videoFrameMonitoringActive=videoSelected;
        }
        private boolean isCurrent(){
          if(listenerOwner!=MainActivity.this.player)return false;
          MediaItem item=listenerOwner.getCurrentMediaItem();
          return item!=null&&currentMediaId.equals(item.mediaId);
        }
        public void onPlayerError(PlaybackException e){
          if(!isCurrent())return;
          saveLiveDiagnostic("PLAYER_ERROR","code="+e.errorCode+" name="+e.getErrorCodeName()+" cause="+(e.getCause()==null?"":e.getCause().getClass().getSimpleName()+": "+e.getCause().getMessage()));
          // HLS live playback can fail only because its playback position fell
          // behind the sliding live window. Re-seek to the live edge once before
          // marking this URL failed; switching sources immediately would be wasteful.
          if(e.errorCode==PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW&&!liveWindowRecoveryAttempted){
            liveWindowRecoveryAttempted=true;
            cancelBufferingFallback();
            cancelPlaybackWatchdog();
            cancelAudioTrackCheck();
            info.setText("直播位置已过期，正在重新连接到直播现场…");
            player.seekToDefaultPosition();
            player.prepare();
            player.play();
            return;
          }
          recordCurrentSourceFailure();
          advanceToNextSourceAutomatically("当前播放源失效（错误代码 "+e.errorCode+"）");
        }
        public void onPlaybackStateChanged(int st){
          if(!isCurrent())return;
          saveLiveDiagnostic("STATE",st==Player.STATE_IDLE?"IDLE":st==Player.STATE_BUFFERING?"BUFFERING":st==Player.STATE_READY?"READY":st==Player.STATE_ENDED?"ENDED":"STATE_"+st);
          if(st==Player.STATE_BUFFERING){
            cancelPlaybackWatchdog();
            cancelAudioTrackCheck();
            boolean firstBuffering=!sourceWasBuffering;
            if(sourceReadyRecorded&&firstBuffering)recordSourceMetric(currentSourceUrl(),"buffer",0L);
            sourceWasBuffering=true;
            if(firstBuffering)showChannelZapMessage(sourceReadyRecorded?"网络波动，正在缓冲…":"正在连接播放源…");
            scheduleBufferingFallback();
          }else if(st==Player.STATE_READY){
            sourceWasBuffering=false;
            if(!sourceReadyRecorded){
              sourceReadyRecorded=true;
              recordSourceMetric(currentSourceUrl(),"ready",android.os.SystemClock.elapsedRealtime()-sourceAttemptStartedAt);
            }
            cancelBufferingFallback();
            // Avoid automatic source switching based on a short audio-startup window on older TV SoCs.
            // Do not reset automaticSwitchCount here: a source that starts and then
            // freezes must not create an endless source-switch loop.
            watchdogLastPosition=player.getCurrentPosition();
            watchdogLastAdvanceAt=android.os.SystemClock.elapsedRealtime();
            sourceReadyAt=watchdogLastAdvanceAt;
            // Start the frame-stall timer only after the player reports READY.
            lastVideoFrameAt=watchdogLastAdvanceAt;
            schedulePlaybackWatchdog();
            // Run the audio-track/output check only after READY; buffering can
            // legitimately pause audio advancement and must not trigger a false failover.
            scheduleAudioTrackCheck();
            if(selected>=0&&selected<channels.size()){
              saveLastChannel();
              info.setText("正在播放："+channels.get(selected).name+"（源 "+(channels.get(selected).activeSource+1)+"/"+channels.get(selected).backups.size()+"）");
              if(manualSourceSwitch){
                showChannelZapMessage(channels.get(selected).name+"\n已连接第 "+(channels.get(selected).activeSource+1)+" / "+channels.get(selected).backups.size()+" 个源");
                manualSourceSwitch=false;
              }
            }
          }else if(st==Player.STATE_IDLE||st==Player.STATE_ENDED){
            cancelPlaybackWatchdog();
            if(st==Player.STATE_IDLE)cancelBufferingFallback();
            if(st==Player.STATE_ENDED)advanceToNextSourceAutomatically("当前播放流已结束");
          }
        }
      });
    }
    // Explicitly drain the previous live item before assigning another source. This
    // prevents stale audio/renderers from surviving rapid channel/source changes.
    player.stop();
    player.clearMediaItems();
    MediaItem item=PlaybackPlayerFactory.buildMediaItem(c.backups.get(c.activeSource),currentMediaId);
    player.setMediaItem(item);
    player.prepare();
    player.play();
    }catch(RuntimeException e){
      String failedMediaId=currentMediaId;
      recordCurrentSourceFailure();
      releaseLivePlayerSafely();
      info.setText("直播播放器启动异常，正在尝试备用源…");
      if(!failedMediaId.isEmpty())advanceToNextSourceAutomatically("直播播放器启动异常");
    }
  }
  private String currentSourceUrl(){
    if(selected<0||selected>=channels.size())return "";
    Channel c=channels.get(selected);
    return c.activeSource>=0&&c.activeSource<c.backups.size()?c.backups.get(c.activeSource):c.url;
  }
  // Persistent playback observations. READY latency is not the same as a rendered first frame;
  // buffering/error events come from the actual ExoPlayer session, not a URL probe.
  private void recordCurrentSourceFailure(){
    if(sourceFailureRecorded)return;
    sourceFailureRecorded=true;
    String failedUrl=currentSourceUrl();
    recordSourceMetric(failedUrl,"failure",0L);
    // Temporarily cool down a failed endpoint to prevent repeated dead-source loops.
    SourceMemoryStore.coolDown(this,failedUrl,120000L);
  }
  private void applyLastKnownGoodSource(Channel c){
    if(c==null||c.backups==null||c.backups.isEmpty())return;
    String remembered=SourceMemoryStore.getLastGood(this,
        SourceMemoryStore.channelKey(c.name,c.group,c.url),
        SourceMemoryStore.legacyChannelKey(c.name,c.group,c.url));
    if(remembered==null)return;
    int index=c.backups.indexOf(remembered);
    if(index>=0)c.activeSource=index;
  }
  private void recordSourceMetric(String url,String event,long readyMs){
    if(url==null||url.isEmpty())return;
    try{
      android.content.SharedPreferences p=getSharedPreferences("mytv",0);
      org.json.JSONObject all=new org.json.JSONObject(p.getString("source_qoe_v1","{}"));
      String key=StableKey.url(url);
      String legacyKey=StableKey.legacyUrl(url);
      org.json.JSONObject m=all.optJSONObject(key);
      if(m==null){m=all.optJSONObject(legacyKey);if(m!=null)all.remove(legacyKey);}
      if(m==null)m=new org.json.JSONObject();
      if("attempt".equals(event))m.put("attempts",m.optInt("attempts",0)+1);
      else if("failure".equals(event))m.put("failures",m.optInt("failures",0)+1);
      else if("buffer".equals(event))m.put("buffers",m.optInt("buffers",0)+1);
      else if("audioCodecError".equals(event))m.put("audioCodecErrors",m.optInt("audioCodecErrors",0)+1);
      else if("audioSinkError".equals(event))m.put("audioSinkErrors",m.optInt("audioSinkErrors",0)+1);
      else if("videoCodecError".equals(event))m.put("videoCodecErrors",m.optInt("videoCodecErrors",0)+1);
      else if("ready".equals(event)){
        int count=m.optInt("ready",0);long avg=m.optLong("avgReadyMs",0L);
        m.put("ready",count+1);m.put("avgReadyMs",count==0?readyMs:((avg*count)+readyMs)/(count+1));
        m.put("lastReady",System.currentTimeMillis());
      }else if("firstFrame".equals(event)){
        int count=m.optInt("firstFrames",0);long avg=m.optLong("avgFirstFrameMs",0L);
        m.put("firstFrames",count+1);
        m.put("avgFirstFrameMs",count==0?readyMs:((avg*count)+readyMs)/(count+1));
        m.put("lastFirstFrame",System.currentTimeMillis());
      }else if("stable".equals(event)){
        m.put("stablePlays",m.optInt("stablePlays",0)+1);
        m.put("lastStable",System.currentTimeMillis());
      }
      m.put("updated",System.currentTimeMillis());all.put(key,m);
      p.edit().putString("source_qoe_v1",all.toString()).apply();
    }catch(Exception ignored){}
  }
  private double observedSourceScore(String url){
    int label=sourceQualityScore(url);
    try{
      String key=StableKey.url(url);
      String legacyKey=StableKey.legacyUrl(url);
      android.content.SharedPreferences prefs=getSharedPreferences("mytv",0);
      org.json.JSONObject measured=new org.json.JSONObject(prefs.getString("source_probe_scores_v1","{}"));
      double probeScore=measured.has(key)?measured.optDouble(key,0.0):measured.optDouble(legacyKey,0.0);
      org.json.JSONObject allQoe=new org.json.JSONObject(prefs.getString("source_qoe_v1","{}"));
      org.json.JSONObject m=allQoe.optJSONObject(key);
      if(m==null)m=allQoe.optJSONObject(legacyKey);
      if(m==null||m.optInt("attempts",0)<2)return probeScore+label*0.01;
      int attempts=Math.max(1,m.optInt("attempts",0));
      int ready=m.optInt("ready",0),fail=m.optInt("failures",0),buffers=m.optInt("buffers",0);
      int codecWarnings=m.optInt("audioCodecErrors",0)+m.optInt("audioSinkErrors",0)+m.optInt("videoCodecErrors",0);
      long lastVerifiedSuccessAt=SourceSuccessTimestampPolicy.latestVerifiedSuccess(
           m.optLong("lastFirstFrame",0L),m.optLong("lastStable",0L));
      double recentSuccessBonus=0.0;
      if(lastVerifiedSuccessAt>0L){
        double ageHours=Math.max(0.0,(System.currentTimeMillis()-lastVerifiedSuccessAt)/3600000.0);
        recentSuccessBonus=Math.max(0.0,100.0-ageHours*4.0);
      }
      // Keep foreground and background rankings on the same attempt-normalized policy.
      double qoeAdjustment=SourceQoeScoringPolicy.adjustment(
          attempts,ready,m.optInt("firstFrames",0),m.optInt("stablePlays",0),
          fail,buffers,m.optLong("avgReadyMs",0L),m.optLong("avgFirstFrameMs",0L),
          codecWarnings);
      double historyWeight=sourceHistoryWeight(m.optLong("updated",0L));
      return probeScore+qoeAdjustment*historyWeight+recentSuccessBonus+label*0.01;
    }catch(Exception ignored){return label*0.01;}
  }
  // 30-day half-life with a 12% floor: old evidence fades gradually,
  // but a source with sparse history never becomes completely unmeasured.
  private double sourceHistoryWeight(long updatedAt){
    if(updatedAt<=0L)return 0.12d;
    long ageMs=Math.max(0L,System.currentTimeMillis()-updatedAt);
    double halfLifeMs=30.0d*24.0d*60.0d*60.0d*1000.0d;
    return Math.max(0.12d,Math.pow(0.5d,ageMs/halfLifeMs));
  }
  private void sortSourcesByObservedQuality(Channel c){
    if(c==null||c.backups==null||c.backups.size()<2)return;
    String active=c.activeSource>=0&&c.activeSource<c.backups.size()?c.backups.get(c.activeSource):c.url;
    ArrayList<String> ordered=new ArrayList<>(c.backups);
    ordered.sort((a,b)->Double.compare(observedSourceScore(b),observedSourceScore(a)));
    if(ordered.equals(c.backups))return;
    c.backups.clear();c.backups.addAll(ordered);
    int ix=c.backups.indexOf(active);c.activeSource=ix>=0?ix:0;
    persist();
  }
  private void toggleNetworkSpeed(){
    boolean enabled=!getSharedPreferences("mytv",0).getBoolean("show_network_speed",false);
    getSharedPreferences("mytv",0).edit().putBoolean("show_network_speed",enabled).apply();
    if(networkSpeedOverlay!=null)networkSpeedOverlay.setVisibility(enabled?View.VISIBLE:View.GONE);
    updateNetworkSpeedMonitor();
    toast(enabled?"已开启右下角网速显示（本应用接收速度）":"已关闭网速显示");
  }
  private void updateNetworkSpeedMonitor(){
    if(networkSpeedUpdater!=null){uiHandler.removeCallbacks(networkSpeedUpdater);networkSpeedUpdater=null;}
    if(networkSpeedOverlay==null)return;
    boolean enabled=getSharedPreferences("mytv",0).getBoolean("show_network_speed",false);
    if(!enabled){networkSpeedOverlay.setVisibility(View.GONE);return;}
    networkSpeedOverlay.setVisibility(View.VISIBLE);
    final long[] previousBytes={android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())};
    final long[] previousAt={android.os.SystemClock.elapsedRealtime()};
    networkSpeedUpdater=new Runnable(){public void run(){
      if(networkSpeedOverlay==null||!getSharedPreferences("mytv",0).getBoolean("show_network_speed",false))return;
      long now=android.os.SystemClock.elapsedRealtime();
      long bytes=android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid());
      if(bytes<0||previousBytes[0]<0){networkSpeedOverlay.setText("网速暂不可用");}
      else{long elapsed=Math.max(1,now-previousAt[0]);long delta=Math.max(0,bytes-previousBytes[0]);double rate=delta*1000.0/elapsed;
        String label=rate>=1024*1024?String.format(Locale.ROOT,"接收 %.2f MB/s",rate/1024/1024):String.format(Locale.ROOT,"接收 %.0f KB/s",rate/1024);
        networkSpeedOverlay.setText(label);
      }
      previousBytes[0]=bytes;previousAt[0]=now;uiHandler.postDelayed(this,1000L);
    }};
    uiHandler.postDelayed(networkSpeedUpdater,1000L);
  }
  private void bufferingSwitchSettingsDialog(){
    int current=getSharedPreferences("mytv",0).getInt("buffer_switch_seconds",12);
    String[] labels={"3 秒后切换（灵敏）","5 秒后切换","8 秒后切换","12 秒后切换（推荐）","15 秒后切换","关闭自动卡顿切换"};
    int[] values={3,5,8,12,15,0};
    int checked=current==3?0:current==5?1:current==8?2:current==15?4:current==0?5:3;
    new AlertDialog.Builder(this).setTitle("卡顿自动切换备用源")
      .setSingleChoiceItems(labels,checked,(dialog,which)->{
        getSharedPreferences("mytv",0).edit().putInt("buffer_switch_seconds",values[which]).apply();
        cancelBufferingFallback();
        if(player!=null&&player.getPlaybackState()==Player.STATE_BUFFERING)scheduleBufferingFallback();
        dialog.dismiss();
        toast(values[which]==0?"已关闭卡顿自动切换":"播放中连续缓冲 "+values[which]+" 秒后尝试下一个源；首次打开会多等待一会儿");
      }).setNegativeButton("关闭",null).show();
  }

  private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
  protected void onStart(){
    super.onStart();
    activityStarted=true;
    updateNetworkSpeedMonitor();
    if(resumePlaybackOnStart&&selected>=0&&selected<channels.size()){
      resumePlaybackOnStart=false;
      startCurrentSource();
    }
  }
  private void setSourceUpdatePlaybackActive(boolean active){
    getSharedPreferences("mytv",0).edit().putBoolean("source_update_playback_active",active).apply();
  }
  protected void onStop(){
    activityStarted=false;
    if(video!=null)video.setKeepScreenOn(false);
    if(networkSpeedUpdater!=null){uiHandler.removeCallbacks(networkSpeedUpdater);networkSpeedUpdater=null;}
    setSourceUpdatePlaybackActive(false);
    super.onStop();
    saveLastChannel();
    resumePlaybackOnStart=selected>=0&&selected<channels.size();
    cancelBufferingFallback();
    cancelPlaybackWatchdog();
    cancelAudioTrackCheck();
    releaseLivePlayerSafely();
  }
  protected void onDestroy(){
    if(video!=null)video.setKeepScreenOn(false);
    releaseLivePlayerSafely();
    super.onDestroy();
    if(pendingSearchRefresh!=null)uiHandler.removeCallbacks(pendingSearchRefresh);
    cancelPlaybackWatchdog();
    worker.shutdownNow();
    posterWorker.shutdownNow();
    playlistFetchWorker.shutdownNow();
  }

}