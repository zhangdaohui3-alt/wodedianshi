package com.wodedianshi.tv;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;
public class SourceDiscoveryGitHubSearchPolicyTest {
 @Test public void searchesMultipleVODAndIPTVEcosystems(){
  List<String> urls=SourceDiscoveryGitHubSearchPolicy.searchUrls();assertEquals(7,urls.size());
  for(String u:urls){assertTrue(u.startsWith("https://api.github.com/search/repositories?q="));assertTrue(u.contains("per_page=25"));}
  assertTrue(urls.get(0).contains("TVBox"));assertTrue(urls.get(1).contains("CatVod"));assertTrue(urls.get(2).contains("MacCMS"));assertTrue(urls.get(3).contains("%E8%A7%86%E9%A2%91%E6%BA%90") || urls.get(3).contains("MacCMS"));\n  assertTrue(urls.get(5).contains("IPTV"));
 }
 @Test public void ranksMaintainedRelevantRepositoriesAboveStaleUnrelatedOnes(){
  String json="{\"items\":["+
   "{\"full_name\":\"owner/stale\",\"default_branch\":\"main\",\"stargazers_count\":9000,\"forks_count\":900,\"pushed_at\":\"2019-01-01T00:00:00Z\",\"language\":\"C\",\"description\":\"unrelated library\"},"+
   "{\"full_name\":\"owner/active\",\"default_branch\":\"main\",\"stargazers_count\":180,\"forks_count\":35,\"pushed_at\":\"2099-01-01T00:00:00Z\",\"language\":\"Java\",\"description\":\"TVBox IPTV VOD CMS source adapter\"}]}";
  List<SourceDiscoveryGitHubSearchPolicy.Candidate> rows=SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);
  assertEquals(2,rows.size());assertEquals("active",rows.get(0).repository);assertTrue(rows.get(0).qualityScore>rows.get(1).qualityScore);
 }
 @Test public void parsesCandidatesAndPreservesDefaultBranch(){
  String json="{\"items\":[{\"full_name\":\"owner/first\",\"default_branch\":\"release/v2\"}]}";
  List<SourceDiscoveryGitHubSearchPolicy.Candidate> r=SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);
  assertEquals(1,r.size());assertEquals("release/v2",r.get(0).defaultBranch);assertEquals("https://github.com/owner/first",r.get(0).repositoryUrl());
 }
 @Test public void rejectsArchivedMalformedAndDuplicateRepositories(){
  String json="{\"items\":[{\"full_name\":\"owner/active\"},{\"full_name\":\"owner/active\"},{\"full_name\":\"owner/old\",\"archived\":true},{\"full_name\":\"bad/name/extra\"},{\"full_name\":\"owner/../bad\"}]}";
  List<SourceDiscoveryGitHubSearchPolicy.Candidate> r=SourceDiscoveryGitHubSearchPolicy.parseSearchResults(json);assertEquals(1,r.size());assertEquals("active",r.get(0).repository);
 }
 @Test public void rotatesRepositoryBatchAcrossTheWholeDeduplicatedPool(){
  ArrayList<SourceDiscoveryGitHubSearchPolicy.Candidate> cs=new ArrayList<>();
  for(int i=0;i<5;i++)cs.addAll(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("{\"items\":[{\"full_name\":\"owner/repo"+i+"\",\"default_branch\":\"main\"}]}"));
  SourceDiscoveryGitHubSearchPolicy.Batch a=SourceDiscoveryGitHubSearchPolicy.selectBatch(cs,"",2);assertEquals("https://github.com/owner/repo0",a.candidates.get(0).repositoryUrl());
  SourceDiscoveryGitHubSearchPolicy.Batch b=SourceDiscoveryGitHubSearchPolicy.selectBatch(cs,a.nextCursor,2);assertEquals("https://github.com/owner/repo2",b.candidates.get(0).repositoryUrl());
  SourceDiscoveryGitHubSearchPolicy.Batch c=SourceDiscoveryGitHubSearchPolicy.selectBatch(cs,b.nextCursor,2);assertEquals("https://github.com/owner/repo4",c.candidates.get(0).repositoryUrl());assertEquals("https://github.com/owner/repo0",c.candidates.get(1).repositoryUrl());
 }
 @Test public void malformedSearchResponseIsEmpty(){assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("not-json").isEmpty());assertTrue(SourceDiscoveryGitHubSearchPolicy.parseSearchResults("{}").isEmpty());assertTrue(SourceDiscoveryGitHubSearchPolicy.isSafeBranch("release/v2"));assertFalse(SourceDiscoveryGitHubSearchPolicy.isSafeBranch("../escape"));}
}