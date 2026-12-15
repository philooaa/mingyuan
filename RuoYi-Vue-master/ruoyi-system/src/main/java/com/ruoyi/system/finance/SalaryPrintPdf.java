package com.ruoyi.system.finance;

import java.io.*;
import java.math.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/** A4 landscape, repeated headers, wrapped names, per-column totals. No server-side file is retained. */
public final class SalaryPrintPdf {
    private SalaryPrintPdf() {}
    private record Column(String key,String title,float width) {}
    private static boolean nonzero(List<Map<String,Object>> rows,String key) {return rows.stream().anyMatch(r->new BigDecimal(Objects.toString(r.get(key),"0")).signum()!=0);}
    private static List<Column> columns(String scope,List<Map<String,Object>> rows) {
        if("staff".equals(scope))return List.of(new Column("name","员工姓名",190),new Column("base","基本工资（底薪）",155),new Column("commission","当月提成金额",155),new Column("total","应发工资合计",165),new Column("status","状态",130));
        var columns=new ArrayList<>(List.of(new Column("name","教师姓名",100),new Column("base","基本工资（底薪）",85),new Column("count","班课签到人次",75),new Column("price","每人次单价",75),new Column("attendance","班课人次提成",90),new Column("classes","班课课时费",90),new Column("singles","一对一课时费",100)));
        if(nonzero(rows,"commission"))columns.add(new Column("commission","额外固定提成",85));
        if(nonzero(rows,"other"))columns.add(new Column("other","其他调整",80));
        columns.add(new Column("total","应发工资合计",95));columns.add(new Column("status","状态",80));return columns;
    }
    public static byte[] render(String month,String scope,List<Map<String,Object>> rows)throws IOException {
        if(!Set.of("teachers","staff").contains(scope) || rows.stream().anyMatch(r->!scope.equals(r.get("scope"))))throw new IllegalArgumentException("请选择同一类别的工资");
        var columns=columns(scope,rows);float size="staff".equals(scope)?11:9;
        var keys=columns.stream().map(Column::key).toList();
        try(var doc=new PDDocument();var input=SalaryPrintPdf.class.getResourceAsStream("/finance/fonts/NotoSansSC-Regular.ttf");var output=new ByteArrayOutputStream()) {
            if(input==null)throw new IOException("Missing Chinese font");
            var font=PDType0Font.load(doc,input,true);
            float scale=(PDRectangle.A4.getHeight()-48)/(float)columns.stream().mapToDouble(Column::width).sum();
            var totals=new LinkedHashMap<String,Object>();totals.put("name","合计（"+rows.size()+"人）");totals.put("price","—");totals.put("status","");
            for(String key:keys)if(!Set.of("name","price","status").contains(key))totals.put(key,rows.stream().map(r->new BigDecimal(Objects.toString(r.get(key),"0"))).reduce(BigDecimal.ZERO,BigDecimal::add));
            var data=new ArrayList<>(rows);data.add(totals);
            int page=0,index=0;
            while(index<data.size()) {
                var sheet=new PDPage(new PDRectangle(PDRectangle.A4.getHeight(),PDRectangle.A4.getWidth()));doc.addPage(sheet);page++;
                try(var stream=new PDPageContentStream(doc,sheet)) {
                    text(stream,font,"名远教育 · "+month+("staff".equals(scope)?" 综合岗工资单":" 教师工资单"),24,sheet.getMediaBox().getHeight()-34,17);
                    String formula="staff".equals(scope)?"月工资＝底薪＋当月提成金额":"月工资＝底薪＋班课人次提成＋班课课时费＋一对一课时费";
                    if("teachers".equals(scope) && nonzero(rows,"commission"))formula+="＋额外固定提成";
                    if("teachers".equals(scope) && nonzero(rows,"other"))formula+="＋其他调整";
                    text(stream,font,formula,24,sheet.getMediaBox().getHeight()-55,10);
                    text(stream,font,"金额单位为元，预估工资以当前看板计算为准。",24,sheet.getMediaBox().getHeight()-72,9);
                    float y=sheet.getMediaBox().getHeight()-86;
                    y=tableRow(stream,font,columns.stream().map(Column::title).toList(),y,scale,true,columns,size);
                    while(index<data.size()) {
                        var row=data.get(index);var values=new ArrayList<String>();
                        for(String key:keys) {
                            Object v=row.get(key);String value=Objects.toString(v,"");
                            if(v instanceof Number) value=new BigDecimal(v.toString()).setScale("count".equals(key)?0:2,RoundingMode.HALF_UP).toPlainString();
                            values.add(value);
                        }
                        float height=height(values,font,scale,columns,size);
                        if(height>sheet.getMediaBox().getHeight()-170)throw new IOException("工资单单行内容过长");
                        if(y-height<40)break;
                        y=tableRow(stream,font,values,y,scale,index==data.size()-1,columns,size);index++;
                    }
                    text(stream,font,"第 "+page+" 页",sheet.getMediaBox().getWidth()-80,20,8);
                }
            }
            doc.save(output);return output.toByteArray();
        }
    }
    private static List<String> wrap(String value,PDType0Font font,float width,float size)throws IOException {
        var lines=new ArrayList<String>();var line=new StringBuilder();
        for(int cp:value.codePoints().filter(c->c>=32).toArray()) {
            String ch=new String(Character.toChars(cp));
            try{font.getStringWidth(ch);}catch(IllegalArgumentException e){ch="?";}
            if(line.length()>0 && font.getStringWidth(line.toString()+ch)*size/1000>width) {lines.add(line.toString());line.setLength(0);}
            line.append(ch);
        }
        lines.add(line.toString());return lines;
    }
    private static float height(List<String> values,PDType0Font font,float scale,List<Column> columns,float size)throws IOException {
        int lines=1;for(int i=0;i<values.size();i++)lines=Math.max(lines,wrap(values.get(i),font,columns.get(i).width()*scale-8,size).size());
        return lines*(size+4)+14;
    }
    private static float tableRow(PDPageContentStream s,PDType0Font font,List<String> values,float y,float scale,boolean shade,List<Column> columns,float size)throws IOException {
        float h=height(values,font,scale,columns,size),x=24;
        for(int i=0;i<values.size();i++) {
            float width=columns.get(i).width()*scale;
            if(shade){s.setNonStrokingColor(0.92f,0.95f,0.98f);s.addRect(x,y-h,width,h);s.fill();}
            s.setStrokingColor(0.70f,0.75f,0.80f);s.setLineWidth(0.4f);s.addRect(x,y-h,width,h);s.stroke();
            float lineY=y-size-8;for(String line:wrap(values.get(i),font,width-8,size)){text(s,font,line,x+4,lineY,size);lineY-=size+4;}
            x+=width;
        }
        return y-h;
    }
    private static void text(PDPageContentStream s,PDType0Font font,String text,float x,float y,float size)throws IOException {
        s.setNonStrokingColor(0f,0f,0f);s.beginText();s.setFont(font,size);s.newLineAtOffset(x,y);s.showText(text);s.endText();
    }
}
