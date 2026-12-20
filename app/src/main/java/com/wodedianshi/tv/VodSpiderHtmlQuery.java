package com.wodedianshi.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.DataNode;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.jsoup.select.QueryParser;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Bounded, one-pass implementation of CatVod's QuickJS htmlQuery(source, plan) contract. */
public final class VodSpiderHtmlQuery {
    private static final int MAX_HTML_CHARS = 2_097_152;
    private static final int MAX_PLAN_CHARS = 16_384;
    private static final int MAX_RESULT_CHARS = 1_048_576;
    private static final int MAX_QUERIES = 16;
    private static final int MAX_FIELDS = 32;
    private static final int MAX_ROWS = 1_024;

    private VodSpiderHtmlQuery() {}

    public static String query(String source, String planJson) throws JSONException {
        if (source == null) throw new IllegalArgumentException("HTML source is required");
        if (source.length() > MAX_HTML_CHARS) throw new IllegalArgumentException("HTML exceeds 2 MiB limit");
        if (planJson == null || planJson.length() > MAX_PLAN_CHARS)
            throw new IllegalArgumentException("HTML query plan exceeds 16 KiB limit");

        JSONObject plan = new JSONObject(planJson);
        JSONObject queries = plan.optJSONObject("queries");
        if (queries == null || queries.length() < 1 || queries.length() > MAX_QUERIES)
            throw new IllegalArgumentException("queries must contain 1..16 named queries");

        ArrayList<QueryPlan> validated = new ArrayList<>();
        for (Iterator<String> keys = queries.keys(); keys.hasNext();) {
            String name = keys.next();
            requireName(name, "query");
            JSONObject query = queries.optJSONObject(name);
            if (query == null) throw new IllegalArgumentException("query must be an object: " + name);
            for (Iterator<String> options = query.keys(); options.hasNext();) {
                String option = options.next();
                if (!"selector".equals(option) && !"fields".equals(option) && !"maxRows".equals(option))
                    throw new IllegalArgumentException("unknown query option: " + option);
            }
            String selector = requiredString(query, "selector");
            QueryParser.parse(selector);
            JSONObject fields = query.optJSONObject("fields");
            if (fields == null || fields.length() < 1 || fields.length() > MAX_FIELDS)
                throw new IllegalArgumentException("fields must contain 1..32 entries: " + name);
            Object rawMaxRows = query.opt("maxRows");
            int maxRows = MAX_ROWS;
            if (rawMaxRows != null) {
                if (!(rawMaxRows instanceof Number)
                        || ((Number) rawMaxRows).doubleValue() != ((Number) rawMaxRows).intValue())
                    throw new IllegalArgumentException("maxRows must be an integer");
                maxRows = ((Number) rawMaxRows).intValue();
            }
            if (maxRows < 1 || maxRows > MAX_ROWS)
                throw new IllegalArgumentException("maxRows must be 1..1024: " + name);
            ArrayList<FieldPlan> fieldPlans = new ArrayList<>();
            for (Iterator<String> fieldKeys = fields.keys(); fieldKeys.hasNext();) {
                String fieldName = fieldKeys.next();
                requireName(fieldName, "field");
                JSONObject field = fields.optJSONObject(fieldName);
                if (field == null) throw new IllegalArgumentException("field must be an object: " + fieldName);
                for (Iterator<String> options = field.keys(); options.hasNext();) {
                    String option = options.next();
                    if (!"selector".equals(option) && !"attribute".equals(option) && !"all".equals(option))
                        throw new IllegalArgumentException("unknown field option: " + option);
                }
                String fieldSelector = field.has("selector") ? requiredString(field, "selector") : null;
                String attribute = field.has("attribute") ? requiredString(field, "attribute") : null;
                Object allValue = field.opt("all");
                if (allValue != null && !(allValue instanceof Boolean))
                    throw new IllegalArgumentException("field all must be boolean");
                boolean all = field.optBoolean("all", false);
                if (fieldSelector != null) QueryParser.parse(fieldSelector);
                fieldPlans.add(new FieldPlan(fieldName, fieldSelector, attribute, all));
            }
            validated.add(new QueryPlan(name, selector, maxRows, fieldPlans));
        }

        Document document = Jsoup.parse(source);
        JSONObject result = new JSONObject();
        int resultChars = 0;
        for (QueryPlan query : validated) {
            Elements rows = document.select(query.selector);
            JSONArray values = new JSONArray();
            int count = Math.min(rows.size(), query.maxRows);
            for (int i = 0; i < count; i++) {
                Element row = rows.get(i);
                JSONObject record = new JSONObject();
                for (FieldPlan field : query.fields) {
                    List<Element> matches = selectField(row, field.selector);
                    if (field.all) {
                        JSONArray allValues = new JSONArray();
                        for (Element match : matches) allValues.put(readField(match, field.attribute));
                        record.put(field.name, allValues);
                    } else {
                        record.put(field.name, matches.isEmpty()
                                ? JSONObject.NULL : readField(matches.get(0), field.attribute));
                    }
                }
                String rowJson = record.toString();
                resultChars += rowJson.length() + 1;
                if (resultChars > MAX_RESULT_CHARS)
                    throw new IllegalArgumentException("HTML query result exceeds 1 MiB limit");
                values.put(record);
            }
            result.put(query.name, values);
        }
        String json = result.toString();
        if (json.length() > MAX_RESULT_CHARS)
            throw new IllegalArgumentException("HTML query result exceeds 1 MiB limit");
        return json;
    }

    private static List<Element> selectField(Element row, String selector) {
        ArrayList<Element> result = new ArrayList<>();
        if (selector == null) {
            result.add(row);
            return result;
        }
        for (Element match : row.select(selector)) if (match != row) result.add(match);
        return result;
    }

    private static Object readField(Element element, String attribute) {
        if (attribute != null) return element.hasAttr(attribute) ? element.attr(attribute) : JSONObject.NULL;
        StringBuilder text = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override public void head(Node node, int depth) {
                if (node instanceof TextNode) text.append(((TextNode) node).getWholeText());
                else if (node instanceof DataNode) text.append(((DataNode) node).getWholeData());
            }
            @Override public void tail(Node node, int depth) { }
        }, element);
        return text.toString();
    }

    private static String requiredString(JSONObject object, String key) {
        Object value = object.opt(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty())
            throw new IllegalArgumentException(key + " must be a non-empty string");
        return ((String) value).trim();
    }

    private static void requireName(String value, String kind) {
        if (value == null || value.trim().isEmpty() || value.length() > 128)
            throw new IllegalArgumentException(kind + " name must contain 1..128 characters");
    }

    private static final class QueryPlan {
        final String name, selector;
        final int maxRows;
        final List<FieldPlan> fields;
        QueryPlan(String name, String selector, int maxRows, List<FieldPlan> fields) {
            this.name = name; this.selector = selector; this.maxRows = maxRows; this.fields = fields;
        }
    }

    private static final class FieldPlan {
        final String name, selector, attribute;
        final boolean all;
        FieldPlan(String name, String selector, String attribute, boolean all) {
            this.name = name; this.selector = selector; this.attribute = attribute; this.all = all;
        }
    }
}
