package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;

/**
 * Applies the stricter trust contract used only by the remotely refreshed
 * project registry. Manual user imports keep their existing compatibility.
 *
 * A registry row is eligible only after a maintainer has explicitly reviewed
 * the source for both catalogue and playback rights and linked HTTPS evidence.
 * This is a review gate, not an automated legal determination.
 */
public final class VodSourceRegistryManifestPolicy {
    private VodSourceRegistryManifestPolicy() {}

    public static VodSourceImportParser.Result parse(String manifest) {
        ArrayList<String> rejected = new ArrayList<>();
        if (manifest == null || manifest.trim().isEmpty()) {
            rejected.add("影视源清单为空");
            return new VodSourceImportParser.Result(new ArrayList<>(), rejected);
        }
        try {
            JSONObject root = new JSONObject(manifest);
            JSONArray sources = root.optJSONArray("sources");
            if (sources == null) {
                rejected.add("远程影视源清单缺少 sources 数组");
                return new VodSourceImportParser.Result(new ArrayList<>(), rejected);
            }
            JSONArray approved = new JSONArray();
            for (int i = 0; i < sources.length(); i++) {
                JSONObject row = sources.optJSONObject(i);
                if (row == null) {
                    rejected.add("第 " + (i + 1) + " 条来源格式无效");
                    continue;
                }
                String name = row.optString("name", row.optString("id", "第 " + (i + 1) + " 条来源"));
                String status = row.optString("reviewStatus", "").trim();
                String scope = row.optString("authorizationScope", "").trim();
                String evidence = row.optString("authorizationEvidence", "").trim();
                if (!"approved".equalsIgnoreCase(status)
                        || !"catalog_and_playback".equalsIgnoreCase(scope)
                        || !isHttpsEvidence(evidence)) {
                    rejected.add(name + "：缺少目录与播放授权审核状态或 HTTPS 证据链接");
                    continue;
                }
                approved.put(row);
            }
            JSONObject filtered = new JSONObject();
            filtered.put("sources", approved);
            VodSourceImportParser.Result parsed = VodSourceImportParser.parse(filtered.toString());
            rejected.addAll(parsed.rejected);
            return new VodSourceImportParser.Result(parsed.sources, rejected);
        } catch (JSONException invalid) {
            rejected.add("远程影视源清单 JSON 无法解析");
            return new VodSourceImportParser.Result(new ArrayList<>(), rejected);
        }
    }

    static boolean isHttpsEvidence(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getHost() != null
                    && uri.getUserInfo() == null;
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
