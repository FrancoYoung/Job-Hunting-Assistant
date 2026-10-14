package com.jobassistant.modules.account.bootstrap;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.io.Console;
import java.util.Arrays;

@Component
@Profile("account-admin-bootstrap")
public class AdminBootstrapRunner implements ApplicationRunner {
    private final AdminBootstrapService initialization;
    private final ConfigurableApplicationContext context;
    public AdminBootstrapRunner(AdminBootstrapService initialization, ConfigurableApplicationContext context) {
        this.initialization = initialization; this.context = context;
    }

    @Override
    public void run(ApplicationArguments ignored) {
        char[] consolePassword = null;
        try {
            String username = System.getenv("ACCOUNT_ADMIN_USERNAME");
            String password = System.getenv("ACCOUNT_ADMIN_PASSWORD");
            Console console = System.console();
            if (username == null && console != null) username = console.readLine("管理员用户名：");
            if (password == null && console != null) {
                consolePassword = console.readPassword("管理员密码（12–128 个字符）：");
                if (consolePassword != null) password = new String(consolePassword);
            }
            if (username == null || password == null) {
                throw new IllegalStateException("Missing administrator initialization input");
            }
            initialization.initialize(username, password);
            System.out.println("管理员已创建，初始化进程即将退出。");
        } catch (Exception rejected) {
            // Never attach the original database/parser exception or echo environment credentials.
            throw new IllegalStateException("管理员初始化失败：请检查配置、数据库及现有管理员或用户名；已有账号不会被覆盖。");
        } finally {
            if (consolePassword != null) Arrays.fill(consolePassword, '\0');
            context.close();
        }
    }
}
