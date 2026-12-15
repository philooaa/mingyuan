package com.ruoyi.system.service;

import com.alibaba.fastjson2.JSON;
import com.ruoyi.system.shop.ShopRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.*;
import java.util.*;

public final class ScheduleAdjustmentArchiveCommand {
    public static void main(String[] args) throws Exception {
        if(args.length!=2 || !Set.of("preview","apply").contains(args[0]))throw new IllegalArgumentException("preview|apply archive-directory");
        var dir=Path.of(args[1]).toAbsolutePath();Files.createDirectories(dir);
        String schema=System.getenv().getOrDefault("MYSQL_DATABASE","mingyuaneduminiapp");
        if(!schema.matches("[A-Za-z0-9_]+"))throw new IllegalArgumentException("schema");
        var db=new ShopRepository(new DriverManagerDataSource("jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai&characterEncoding=utf8",System.getenv().getOrDefault("MYSQL_USER","root"),System.getenv("MYSQL_PASSWORD")));
        boolean preview="preview".equals(args[0]);
        var result=db.transactions().execute(tx->{
            if(preview)tx.setRollbackOnly();
            return ScheduleAdjustmentArchive.run(db,snapshot->{
                try { Files.writeString(dir.resolve("before.json"),JSON.toJSONString(snapshot),StandardOpenOption.CREATE_NEW); }
                catch(Exception e){throw new IllegalStateException("Archive could not be saved",e);}
            });
        });
        Files.writeString(dir.resolve(preview?"preview.json":"committed.json"),JSON.toJSONString(result),StandardOpenOption.CREATE_NEW);
        System.out.println(args[0]+" "+JSON.toJSONString(result));
    }
}
