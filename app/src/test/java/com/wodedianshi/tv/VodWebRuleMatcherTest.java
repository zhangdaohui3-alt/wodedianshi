package com.wodedianshi.tv;
import org.junit.Test;
import static org.junit.Assert.*;
public class VodWebRuleMatcherTest {
 @Test public void matchesOnlyConfiguredHostAndMediaPattern(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"video.example.com\"],\"regex\":[\"\\\\.m3u8(?:\\\\?|$)\"]}]}");
  assertTrue(r.matches("https://video.example.com/watch","https://cdn.example.net/a.m3u8?token=1"));
  assertFalse(r.matches("https://other.example.com/watch","https://cdn.example.net/a.m3u8"));
  assertFalse(r.matches("https://video.example.com/watch","https://cdn.example.net/poster.jpg"));
 }
 @Test public void excludesAdsAndSupportsSubdomains(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"example.com\"],\"regex\":[\"m3u8\"],\"exclude\":[\"/ad/\"]}]}");
  assertTrue(r.matches("https://www.example.com/watch","https://cdn.example.com/video.m3u8"));
  assertFalse(r.matches("https://www.example.com/watch","https://cdn.example.com/ad/video.m3u8"));
 }
 @Test public void supportsTvBoxWildcardHosts(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"*.example.com\"],\"regex\":[\"m3u8\"]}]}");
  assertTrue(r.matches("https://video.example.com/watch","https://cdn.example.net/a.m3u8"));
  assertTrue(r.matches("https://example.com/watch","https://cdn.example.net/a.m3u8"));
  assertFalse(r.matches("https://notexample.com/watch","https://cdn.example.net/a.m3u8"));
 }
 @Test public void supportsGlobalWildcardHost(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"*\"],\"regex\":[\"\\\\.m3u8(?:\\\\?|$)\"]}]}");
  assertTrue(r.matches("https://any-site.example/watch","https://cdn.other.net/video.m3u8"));
  assertFalse(r.matches("https://any-site.example/watch","https://cdn.other.net/poster.jpg"));
 }
 @Test public void matchesHostEmbeddedInParserUrl(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"video.example.com\"],\"regex\":[\"parser\"]}]}");
  assertTrue(r.matches("https://player.invalid/watch","https://jx.invalid/parse?url=https%3A%2F%2Fvideo.example.com%2Fvip"));
 }
 @Test public void acceptsRawImportedRulesArray() throws org.json.JSONException {
  org.json.JSONObject rule = new org.json.JSONObject();
  rule.put("hosts", new org.json.JSONArray().put("*.example.com"));
  rule.put("regex", new org.json.JSONArray().put("m3u8"));
  String json = new org.json.JSONArray().put(rule).toString();
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig(json);
  assertTrue(r.matches("https://video.example.com/watch","https://cdn.invalid/a.m3u8"));
 }

 @Test public void ignoresInvalidUrlsAndInvalidRegexes(){
  VodWebRuleMatcher r=VodWebRuleMatcher.fromConfig("{\"rules\":[{\"hosts\":[\"example.com\"],\"regex\":[\"[\"]}]}");
  assertFalse(r.matches("file:///tmp/page","https://cdn.example.com/a.m3u8"));
  assertFalse(r.matches("https://example.com","javascript:alert(1)"));
 }
}