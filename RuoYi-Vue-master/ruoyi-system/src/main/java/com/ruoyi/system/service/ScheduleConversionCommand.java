package com.ruoyi.system.service;

import com.ruoyi.system.shop.ShopRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Explicit offline operation only. Does not run at application startup. */
public final class ScheduleConversionCommand {
    private ScheduleConversionCommand() {}
    public static void main(String[] args) {
        if (args.length!=1 || !("preview".equals(args[0]) || "apply".equals(args[0])))
            throw new IllegalArgumentException("Specify preview or apply");
        boolean preview="preview".equals(args[0]);
        String schema=System.getenv().getOrDefault("MYSQL_DATABASE","mingyuaneduminiapp");
        if (!schema.matches("[A-Za-z0-9_]+")) throw new IllegalArgumentException("Invalid database name");
        var db=new ShopRepository(new DriverManagerDataSource(
            "jdbc:mysql://127.0.0.1:3306/"+schema+"?serverTimezone=Asia/Shanghai&characterEncoding=utf8",
            System.getenv().getOrDefault("MYSQL_USER","root"),System.getenv("MYSQL_PASSWORD")));
        var summary=db.transactions().execute(tx -> ScheduleRuleCatalog.migrate(db,preview));
        System.out.println(schema+" "+args[0]+" "+summary);
    }
}
