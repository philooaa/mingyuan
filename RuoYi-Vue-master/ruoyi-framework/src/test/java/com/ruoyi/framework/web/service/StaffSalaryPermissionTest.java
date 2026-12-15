package com.ruoyi.framework.web.service;

import com.ruoyi.common.core.domain.entity.SysRole;
import com.ruoyi.common.core.domain.entity.SysUser;
import com.ruoyi.common.core.domain.model.LoginUser;
import com.ruoyi.system.controller.MiniAppStaffSalaryController;
import com.ruoyi.system.service.StaffSalaryService;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import static org.junit.jupiter.api.Assertions.*;

class StaffSalaryPermissionTest {
    @Configuration
    @EnableMethodSecurity(proxyTargetClass=true)
    static class Config {
        @Bean(name="ss") PermissionService permissions() {return new PermissionService();}
        @Bean StaffSalaryService service() {return new StaffSalaryService(null) {
            @Override public List<Map<String,Object>> people() {return List.of();}
            @Override public List<Map<String,Object>> salaries(String month) {return List.of();}
            @Override public Map<String,Object> saveConfig(long id,ConfigEdit body,String actor) {return Map.of();}
            @Override public Map<String,Object> saveMonth(long id,String month,MonthEdit body,String actor) {return Map.of();}
        };}
        @Bean MiniAppStaffSalaryController controller(StaffSalaryService service) {return new MiniAppStaffSalaryController(service);}
        @Bean com.ruoyi.system.controller.MiniAppSalaryPrintController printController() {
            return new com.ruoyi.system.controller.MiniAppSalaryPrintController(new com.ruoyi.system.service.SalaryPrintService(null,null){
                @Override public List<Map<String,Object>> rows(String month,String scope){return List.of();}
            });
        }
    }
    private void login(String role,Set<String> permissions) {
        var assigned=new SysRole();assigned.setRoleId(99L);assigned.setRoleKey(role);assigned.setStatus("0");assigned.setDelFlag("0");
        var user=new SysUser();user.setUserId(99L);user.setUserName("permission-test");user.setRoles(List.of(assigned));
        var login=new LoginUser(99L,1L,user,permissions);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(login,null,login.getAuthorities()));
    }
    @BeforeEach void requestContext() {
        var attributes=new HashMap<String,Object>();
        RequestContextHolder.setRequestAttributes((RequestAttributes)java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class<?>[]{RequestAttributes.class},(proxy,method,args)->switch(method.getName()) {
                case "setAttribute" -> {attributes.put(args[0].toString(),args[1]);yield null;}
                case "getAttribute" -> attributes.get(args[0].toString());
                case "removeAttribute" -> attributes.remove(args[0].toString());
                case "getAttributeNames" -> attributes.keySet().toArray(String[]::new);
                default -> null;
            }));
    }
    @AfterEach void clear() {SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}
    @Test void salaryPrintRequiresAdministratorAndBothReadPermissions() throws Exception {
        try(var context=new AnnotationConfigApplicationContext(Config.class)) {
            var controller=context.getBean(com.ruoyi.system.controller.MiniAppSalaryPrintController.class);
            for(String role:List.of("teacher","education","parent")) {
                login(role,Set.of("*:*:*"));
                assertThrows(AccessDeniedException.class,()->controller.rows("2026-12","teachers"));
                assertThrows(AccessDeniedException.class,()->controller.file(null,null));
            }
            for(var permissions:List.of(Set.of("system:finance:list"),Set.of("system:salaryRecord:list"),Set.<String>of())) {
                login("admin",permissions);assertThrows(AccessDeniedException.class,()->controller.rows("2026-12","teachers"));
            }
            login("admin",Set.of("system:finance:list","system:salaryRecord:list"));
            assertEquals(200,controller.rows("2026-12","teachers").get("code"));
        }
    }
    @Test void nonAdministratorsCannotReadOrWriteEvenWithSalaryPermissions() {
        try(var context=new AnnotationConfigApplicationContext(Config.class)) {
            var controller=context.getBean(MiniAppStaffSalaryController.class);
            for(String role:List.of("parent","teacher","education")) {
                login(role,Set.of("*:*:*"));
                assertThrows(AccessDeniedException.class,controller::people);
                assertThrows(AccessDeniedException.class,()->controller.months("2026-12"));
                assertThrows(AccessDeniedException.class,()->controller.config(10,new StaffSalaryService.ConfigEdit(BigDecimal.TEN,1)));
                assertThrows(AccessDeniedException.class,()->controller.saveMonth(10,"2026-12",new StaffSalaryService.MonthEdit(BigDecimal.TEN,1,1)));
            }
            login("admin",Set.of("*:*:*"));assertEquals(200,controller.people().get("code"));assertEquals(200,controller.months("2026-12").get("code"));
        }
    }
    @Test void administratorReadPermissionsDoNotGrantSalaryWritesOrCreatePermission() {
        try(var context=new AnnotationConfigApplicationContext(Config.class)) {
            var controller=context.getBean(MiniAppStaffSalaryController.class);
            login("admin",Set.of("system:salaryConfig:list","system:salaryRecord:list","system:finance:list"));
            assertEquals(200,controller.people().get("code"));assertEquals(200,controller.months("2026-12").get("code"));
            assertThrows(AccessDeniedException.class,()->controller.config(10,new StaffSalaryService.ConfigEdit(BigDecimal.TEN,1)));
            assertThrows(AccessDeniedException.class,()->controller.saveMonth(10,"2026-12",new StaffSalaryService.MonthEdit(BigDecimal.TEN,1,1)));
            login("admin",Set.of("system:salaryConfig:list","system:salaryConfig:edit","system:salaryRecord:list","system:salaryRecord:edit","system:finance:list"));
            assertThrows(com.ruoyi.common.exception.ServiceException.class,()->controller.config(10,new StaffSalaryService.ConfigEdit(BigDecimal.TEN,null)));
            assertThrows(com.ruoyi.common.exception.ServiceException.class,()->controller.saveMonth(10,"2026-12",new StaffSalaryService.MonthEdit(BigDecimal.TEN,null,1)));
        }
    }
}
