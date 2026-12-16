package com.pbi.imdi;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("imdi")
public class ImdiProperties {
    private Path outbound = Path.of("work/outbound");
    private int batchSize = 500;
    private Map<String, Feed> feeds = new LinkedHashMap<>();
    public Path getOutbound() { return outbound; }
    public void setOutbound(Path value) { outbound = value; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int value) { batchSize = value; }
    public Map<String, Feed> getFeeds() { return feeds; }
    public void setFeeds(Map<String, Feed> value) { feeds = value; }

    public static class Feed {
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
        private String insertSql = "";
        private java.util.List<String> insertSqls = new java.util.ArrayList<>();
        private String mapping;
        private String transformation = "DIRECT";
        private String catalog = "classpath:mappings/bloomberg/catalog.json";
        private String outputsFile;
        private String instrumentLookupSql = "";
        private java.util.List<String> nullValues = new java.util.ArrayList<>();
        private java.util.List<Output> outputs = new java.util.ArrayList<>();
        private Map<String, FieldMapping> fields = new LinkedHashMap<>();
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
        public String getInsertSql() { return insertSql; }
        public void setInsertSql(String value) { insertSql = value; }
        public java.util.List<String> getInsertSqls() { return insertSqls; }
        public void setInsertSqls(java.util.List<String> value) { insertSqls = value; }
        public String getMapping() { return mapping; }
        public void setMapping(String value) { mapping = value; }
        public String getTransformation() { return transformation; }
        public void setTransformation(String value) { transformation = value; }
        public String getCatalog() { return catalog; }
        public void setCatalog(String value) { catalog = value; }
        public String getOutputsFile() { return outputsFile; }
        public void setOutputsFile(String value) { outputsFile = value; }
        public String getInstrumentLookupSql() { return instrumentLookupSql; }
        public void setInstrumentLookupSql(String value) { instrumentLookupSql = value; }
        public java.util.List<String> getNullValues() { return nullValues; }
        public void setNullValues(java.util.List<String> value) { nullValues = value; }
        public java.util.List<Output> getOutputs() { return outputs; }
        public void setOutputs(java.util.List<Output> value) { outputs = value; }
        public Map<String, FieldMapping> getFields() { return fields; }
        public void setFields(Map<String, FieldMapping> value) { fields = value; }
        public Path getOutbound() { return outbound; }
        public void setOutbound(Path value) { outbound = value; }
        public Path getInbound() { return inbound; }
        public void setInbound(Path value) { inbound = value; }
        public String getRequestFilename() { return requestFilename; }
        public void setRequestFilename(String value) { requestFilename = value; }
        public String getResponseFilename() { return responseFilename; }
        public void setResponseFilename(String value) { responseFilename = value; }
    }

    public static class Output {
        private String dataset;
        private boolean enabled = true;
        private String reason;
        private String insertSql = "";
        private java.util.List<String> insertSqls = new java.util.ArrayList<>();
        public String getDataset() { return dataset; }
        public void setDataset(String value) { dataset = value; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean value) { enabled = value; }
        public String getReason() { return reason; }
        public void setReason(String value) { reason = value; }
        public String getInsertSql() { return insertSql; }
        public void setInsertSql(String value) { insertSql = value; }
        public java.util.List<String> getInsertSqls() { return insertSqls; }
        public void setInsertSqls(java.util.List<String> value) { insertSqls = value; }
    }

    public static class FieldMapping {
        private String source;
        private String type = "STRING";
        private String dateFormat = "yyyyMMdd";
        private java.util.List<String> nullValues = new java.util.ArrayList<>();
        public String getSource() { return source; }
        public void setSource(String value) { source = value; }
        public String getType() { return type; }
        public void setType(String value) { type = value; }
        public String getDateFormat() { return dateFormat; }
        public void setDateFormat(String value) { dateFormat = value; }
        public java.util.List<String> getNullValues() { return nullValues; }
        public void setNullValues(java.util.List<String> value) { nullValues = value; }
    }
}
