package com.liu.knbatch.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 部署环境（生产环境／测试环境）
 * 值来自 NAS 上各环境设置文件的 DEPLOY_ENVIROMENT。邮件标题和画面的环境标识都用这里判断
 */
@Component
public class DeployEnvironment {

    private final String name;

    public DeployEnvironment(@Value("${knbatch.deploy.enviroment}") String name) {
        this.name = name.trim();
    }

    public String getName() {
        return name;
    }

    public boolean isProduction() {
        return "production".equalsIgnoreCase(name) || "prod".equalsIgnoreCase(name) || "生产环境".equals(name);
    }
}
