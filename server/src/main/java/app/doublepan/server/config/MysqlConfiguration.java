package app.doublepan.server.config;

import app.doublepan.server.auth.PasswordHasher;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@Configuration
@Conditional(MysqlConfigured.class)
@EnableTransactionManagement
public class MysqlConfiguration {

    public static final int MAX_POOL_SIZE = 5;

    @Bean
    public DataSource dataSource(Environment env) {
        String url = env.getProperty("doublepan.mysql.url");
        String username = env.getProperty("doublepan.mysql.username");
        if (username == null || username.isBlank()) {
            throw new IllegalStateException(
                    "DOUBLEPAN_MYSQL_USERNAME is required when DOUBLEPAN_MYSQL_URL is set.");
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(env.getProperty("doublepan.mysql.password", ""));
        config.setMaximumPoolSize(MAX_POOL_SIZE);
        config.setMinimumIdle(0);
        config.setPoolName("doublepan");
        config.setConnectionTimeout(10_000);
        config.addDataSourceProperty("connectionTimeZone", "UTC");
        config.addDataSourceProperty("forceConnectionTimeZoneToSession", "true");
        return new HikariDataSource(config);
    }

    @Bean
    public JdbcClient jdbcClient(DataSource dataSource) {
        return JdbcClient.create(dataSource);
    }

    @Bean
    public PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean
    public Flyway flyway(DataSource dataSource) {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();
        return flyway;
    }

    @Bean
    public PasswordHasher passwordHasher(Environment env) {
        int strength = env.getProperty("doublepan.bcrypt-strength", Integer.class, 10);
        if (strength < 4 || strength > 12) {
            strength = 10;
        }
        return new PasswordHasher(strength);
    }
}
