package com.pbi.imdi;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("imdi")
public class ImdiProperties {
    private String lookupCsv;
    public String getLookupCsv() { return lookupCsv; }
    public void setLookupCsv(String value) { lookupCsv = value; }
    private Path outbound = Path.of("work/outbound");
    private Map<String, Feed> feeds = new LinkedHashMap<>();
    public Path getOutbound() { return outbound; }
    public void setOutbound(Path value) { outbound = value; }
    public Map<String, Feed> getFeeds() { return feeds; }
    public void setFeeds(Map<String, Feed> value) { feeds = value; }

    public static class Feed {
        private String lookupCsv;
        public String getLookupCsv() { return lookupCsv; }
        public void setLookupCsv(String value) { lookupCsv = value; }
        private String fieldList;
        private String fileLayout;
        private Path resultFolder = Path.of("work/results");
        public String getFieldList() { return fieldList; }
        public void setFieldList(String value) { fieldList = value; }
        public String getFileLayout() { return fileLayout; }
        public void setFileLayout(String value) { fileLayout = value; }
        public Path getResultFolder() { return resultFolder; }
        public void setResultFolder(Path value) { resultFolder = value; }
        private String product;
        private String dataType;
        private String market;
        private String selectSql = "";
        private String catalog = "classpath:mappings/bloomberg/catalog-main.json";
        private String instrumentLookupSql = "";
        private java.util.List<String> nullValues = new java.util.ArrayList<>();
        private Path outbound;
        private Path inbound = Path.of("work/inbound");
        private String requestFilename = "{product}_{dataType}{region}_SOI_{date}.csv";
        private String responseFilename = "{product}_{dataType}{region}_{date}.out";
        public String getProduct() { return product; }
        public void setProduct(String value) { product = value; }
        public String getDataType() { return dataType; }
        public void setDataType(String value) { dataType = value; }
        public String getMarket() { return market; }
        public void setMarket(String value) { market = value; }
        public String getSelectSql() { return selectSql; }
        public void setSelectSql(String value) { selectSql = value; }
        public String getCatalog() { return catalog; }
        public void setCatalog(String value) { catalog = value; }
        public String getInstrumentLookupSql() { return instrumentLookupSql; }
        public void setInstrumentLookupSql(String value) { instrumentLookupSql = value; }
        public java.util.List<String> getNullValues() { return nullValues; }
        public void setNullValues(java.util.List<String> value) { nullValues = value; }
        public Path getOutbound() { return outbound; }
        public void setOutbound(Path value) { outbound = value; }
        public Path getInbound() { return inbound; }
        public void setInbound(Path value) { inbound = value; }
        public String getRequestFilename() { return requestFilename; }
        public void setRequestFilename(String value) { requestFilename = value; }
        public String getResponseFilename() { return responseFilename; }
        public void setResponseFilename(String value) { responseFilename = value; }
    }

}
