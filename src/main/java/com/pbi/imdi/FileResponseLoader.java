package com.pbi.imdi;

import com.pbi.imdi.transform.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** SELECT-only instrument resolution around the framework-independent file engine. */
@Component
public final class FileResponseLoader {
    private final NamedParameterJdbcTemplate jdbc;
    private final FeedRegistry feeds;
    private final ResourceLoader resources;
    private final ImdiProperties properties;
    public FileResponseLoader(NamedParameterJdbcTemplate jdbc, FeedRegistry feeds, ResourceLoader resources, ImdiProperties properties) {
        this.jdbc=jdbc; this.feeds=feeds; this.resources=resources; this.properties=properties;
    }
    private InputStream open(String location) throws IOException {
        if(location==null || !(location.startsWith("file:") || location.startsWith("classpath:")))
            throw new IllegalArgumentException("File resources require file: or classpath:");
        return resources.getResource(location).getInputStream();
    }
    public ProcessingResult load(Map<String,Object> parameters, ImdiProperties.Feed feed) throws IOException {
        WorkbookCatalog catalog;
        try(InputStream input=open(feed.getCatalog())) {catalog=WorkbookCatalog.load(input);}
        String csv=feed.getLookupCsv()==null?properties.getLookupCsv():feed.getLookupCsv();
        if(csv!=null) try(InputStream input=open(csv)) {catalog=catalog.withLookupCsv(input);}
        Set<String> requested=new LinkedHashSet<>();
        try(InputStream input=open(feed.getFieldList())) {
            String[] lines=new String(input.readAllBytes(),StandardCharsets.UTF_8).replace("\uFEFF","").split("[\\r\\n]+");
            if(lines.length<2 || !lines[0].trim().equals("BBG Field names")) throw new IllegalArgumentException("Expected Data_Fields header");
            for(int i=1;i<lines.length;i++)if(!lines[i].isBlank())requested.add(lines[i].trim());
        }
        List<FileTransformationEngine.Route> routes;
        try(InputStream input=open(feed.getFileLayout())) {routes=FileTransformationEngine.readLayout(input,catalog);}
        String lookup=feeds.sql(feed.getInstrumentLookupSql(),"instrument-lookup-sql","SELECT","WITH");
        LocalDate businessDate=LocalDate.parse(parameters.get("businessDate").toString());
        LocalDate processingDate=LocalDate.parse(parameters.getOrDefault("processingDate",businessDate.toString()).toString());
        String runName=feeds.filename("{feed}-{date}",parameters.get("feed").toString(),businessDate.toString());
        var result=new FileTransformationEngine().run(Path.of(parameters.get("input").toString()),feed.getResultFolder().toAbsolutePath(),runName,
                catalog,routes,processingDate,feed.getNullValues(),requested,source -> {
                    Map<String,Object> bindings=new HashMap<>(parameters);
                    bindings.put("businessDate",Date.valueOf(businessDate));
                    bindings.put("processingDate",Date.valueOf(processingDate));
                    bindings.put("identifier",source.get("_identifier"));
                    List<String> matches=jdbc.query(lookup,bindings,(rs,index)->rs.getString("instrument_code"));
                    if(matches.size()!=1 || matches.get(0)==null || matches.get(0).isBlank())
                        throw new IllegalArgumentException("Expected exactly one destination instrument identifier");
                    return matches.get(0);
                });
        return new ProcessingResult(result.securities,result.records);
    }
}
