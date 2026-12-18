import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Build-time mapping utilities for POSIX launchers; no Python or PowerShell required. */
class MappingTools {
    public static void main(String[] args) throws Exception {
        if (args.length < 3) throw new IllegalArgumentException("Expected export catalog output OR import workbook output [--first-sheet]");
        Path input=Path.of(args[1]), output=Path.of(args[2]).toAbsolutePath();
        String text;
        if (args[0].equals("export")) {
            if (args.length != 3) throw new IllegalArgumentException("Unexpected export arguments");
            LoaderOptions options=new LoaderOptions(); options.setCodePointLimit(8*1024*1024);
            Map<?,?> catalog;
            try(InputStream stream=Files.newInputStream(input)) {catalog=new Yaml(new SafeConstructor(options)).load(stream);}
            List<?> lookups=(List<?>)catalog.get("lookups");
            if(lookups==null || lookups.isEmpty()) throw new IllegalArgumentException("Catalog contains no lookup entries");
            StringBuilder csv=new StringBuilder("\"table\",\"input\",\"output\"\n");
            for(Object item:lookups) {
                Map<?,?> row=(Map<?,?>)item;
                csv.append(csv(row.get("table"))).append(',').append(csv(row.get("input"))).append(',').append(csv(row.get("output"))).append('\n');
            }
            text=csv.toString();
            System.out.println("Exported "+lookups.size()+" lookup entries to "+output);
        } else if(args[0].equals("import")) {
            boolean first=args.length==4 && args[3].equals("--first-sheet");
            if(args.length>3 && !first) throw new IllegalArgumentException("Unexpected import arguments");
            text=json(importWorkbook(input,first))+"\n";
        } else throw new IllegalArgumentException("Unknown operation: "+args[0]);
        Files.createDirectories(output.getParent());
        Path temporary=Files.createTempFile(output.getParent(),".mapping-",".tmp");
        try {Files.writeString(temporary,text,StandardCharsets.UTF_8);Files.move(temporary,output,StandardCopyOption.REPLACE_EXISTING);}
        finally {Files.deleteIfExists(temporary);}
    }
    private static String csv(Object value) {return "\""+(value==null?"":value.toString()).replace("\"","\"\"")+"\"";}
    private static Map<String,Object> importWorkbook(Path path,boolean first) throws Exception {
        try(ZipFile zip=new ZipFile(path.toFile())) {
            List<String> strings=new ArrayList<>();
            NodeList shared=xml(zip,"xl/sharedStrings.xml").getElementsByTagName("si");
            for(int i=0;i<shared.getLength();i++)strings.add(shared.item(i).getTextContent());
            Map<String,String> sheetPaths=new HashMap<>(), relationships=new HashMap<>();
            NodeList rels=xml(zip,"xl/_rels/workbook.xml.rels").getElementsByTagName("Relationship");
            for(int i=0;i<rels.getLength();i++){Element rel=(Element)rels.item(i);String target=rel.getAttribute("Target");relationships.put(rel.getAttribute("Id"),target.startsWith("/")?target.substring(1):"xl/"+target);}
            NodeList sheets=xml(zip,"xl/workbook.xml").getElementsByTagName("sheet");
            for(int i=0;i<sheets.getLength();i++){Element sheet=(Element)sheets.item(i);sheetPaths.put(sheet.getAttribute("name"),relationships.get(sheet.getAttribute("r:id")));}
            String sheet=first?"Main":"MAIN_TBL";
            List<Map<String,Object>> rules=new ArrayList<>(),lookups=new ArrayList<>(),formats=new ArrayList<>();
            for(Map<String,String> r:rows(zip,sheetPaths.get(sheet),strings)) {
                if(r.get("row").equals("1"))continue;
                if(first){
                    if(blank(r.get("C"))||blank(r.get("B"))||blank(r.get("D")))continue;
                    Map<String,String> old=r;r=new HashMap<>();
                    String[] to={"row","C","D","E","F","G","H","I","J","K","L","M","O","R","S","U"};
                    String[] from={"row","C","B","D","E","H","I","J","K","L","M","N","O","P","Q","R"};
                    for(int i=0;i<to.length;i++)r.put(to[i],old.get(from[i]));
                }
                String status;
                if(matches(r.get("U"),"TBD|Unresolved")||"TBD".equalsIgnoreCase(r.get("R"))||"TBD".equalsIgnoreCase(r.get("S")))status="UNRESOLVED";
                else if("0".equals(r.get("M")))status="HELPER";
                else if(matches(r.get("S"),"discard|not used|not available|used in"))status="OMITTED";
                else if(valid(r.get("R"),"[A-Za-z_][A-Za-z_0-9]*")&&valid(r.get("S"),"[A-Za-z_][A-Za-z_0-9.]*"))status="MAPPED";
                else status="UNRESOLVED";
                if(first&&"identifier".equals(r.get("E"))&&"1".equals(r.get("F")))status="MAPPED";
                Map<String,Object> rule=new LinkedHashMap<>();rule.put("row",Integer.parseInt(r.get("row")));
                String[] keys={"batch","dataset","field","source","format","default","lookup","bulkNumber","bulkFormat","udf","range","split","rank","entity","attribute","rule"};
                String[] columns={"C","D","E","F","G","H","I","J","K","L","M","N","O","R","S","U"};
                for(int i=0;i<keys.length;i++)rule.put(keys[i],r.get(columns[i]));rule.put("status",status);rules.add(rule);
            }
            for(Map<String,String> r:rows(zip,sheetPaths.get("A.1 Lookuptable"),strings)) {
                if(!r.get("row").equals("1")&&!blank(r.get("A"))&&r.get("B")!=null&&r.get("C")!=null){
                    Map<String,Object> row=new LinkedHashMap<>();row.put("row",Integer.parseInt(r.get("row")));row.put("table",r.get("A"));row.put("input",r.get("B"));row.put("output",r.get("C"));row.put("description",r.get("D"));lookups.add(row);
                }
            }
            for(Map<String,String> r:rows(zip,sheetPaths.get("A.2 FieldDefinitionFormat"),strings)) {
                Map<String,Object> row=new LinkedHashMap<>();row.put("code",r.get("B"));row.put("name",r.get("C"));row.put("description",r.get("D"));formats.add(row);
            }
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream stream=Files.newInputStream(path)){byte[] buffer=new byte[8192];int length;while((length=stream.read(buffer))!=-1)digest.update(buffer,0,length);}
            StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format("%02X",b&255));
            Map<String,Object> source=new LinkedHashMap<>();source.put("file",path.getFileName().toString());source.put("sha256",hash.toString());source.put("rulesSheet",sheet);source.put("lookupSheet","A.1 Lookuptable");source.put("formatSheet","A.2 FieldDefinitionFormat");
            Map<String,Object> catalog=new LinkedHashMap<>();catalog.put("source",source);catalog.put("rules",rules);catalog.put("lookups",lookups);catalog.put("formats",formats);
            System.out.println("Imported "+rules.size()+" rules and "+lookups.size()+" lookup entries from "+sheet);
            return catalog;
        }
    }
    private static boolean blank(String value){return value==null||value.isEmpty();}
    private static boolean matches(String value,String regex){return value!=null&&java.util.regex.Pattern.compile(regex,java.util.regex.Pattern.CASE_INSENSITIVE).matcher(value).find();}
    private static boolean valid(String value,String regex){return value!=null&&value.matches(regex);}
    private static Document xml(ZipFile zip,String path) throws Exception {
        if(path==null||zip.getEntry(path)==null)throw new IllegalArgumentException("Workbook part missing: "+path);
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        factory.setXIncludeAware(false);factory.setExpandEntityReferences(false);
        try(InputStream stream=zip.getInputStream(zip.getEntry(path))){return factory.newDocumentBuilder().parse(stream);}
    }
    private static List<Map<String,String>> rows(ZipFile zip,String path,List<String> strings) throws Exception {
        NodeList rows=xml(zip,path).getElementsByTagName("row");List<Map<String,String>> result=new ArrayList<>();
        for(int i=0;i<rows.getLength();i++){
            Element row=(Element)rows.item(i);Map<String,String> values=new HashMap<>();values.put("row",row.getAttribute("r"));NodeList cells=row.getElementsByTagName("c");
            for(int j=0;j<cells.getLength();j++){
                Element cell=(Element)cells.item(j);String value=null;NodeList v=cell.getElementsByTagName("v");
                if(v.getLength()>0)value=v.item(0).getTextContent();
                if(cell.getAttribute("t").equals("s")&&value!=null)value=strings.get(Integer.parseInt(value));
                else if(cell.getAttribute("t").equals("inlineStr"))value=cell.getElementsByTagName("is").item(0).getTextContent();
                else if(value==null)value="";
                values.put(cell.getAttribute("r").replaceAll("[0-9]",""),value);
            }
            result.add(values);
        }
        return result;
    }
    private static String json(Object value) {
        if(value==null)return "null";
        if(value instanceof Number)return value.toString();
        if(value instanceof Map){List<String> items=new ArrayList<>();for(Map.Entry<?,?> entry:((Map<?,?>)value).entrySet())items.add(json(entry.getKey())+":"+json(entry.getValue()));return "{"+String.join(",",items)+"}";}
        if(value instanceof List){List<String> items=new ArrayList<>();for(Object item:(List<?>)value)items.add(json(item));return "["+String.join(",",items)+"]";}
        StringBuilder text=new StringBuilder("\"");for(char c:value.toString().toCharArray()){switch(c){case '"':text.append("\\\"");break;case '\\':text.append("\\\\");break;case '\n':text.append("\\n");break;case '\r':text.append("\\r");break;case '\t':text.append("\\t");break;default:if(c<32)text.append(String.format("\\u%04x",(int)c));else text.append(c);}}
        return text.append('"').toString();
    }
}
