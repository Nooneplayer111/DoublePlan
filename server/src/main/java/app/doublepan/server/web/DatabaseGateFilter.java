package app.doublepan.server.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class DatabaseGateFilter extends OncePerRequestFilter {

    public static final String MESSAGE =
            "MySQL is not configured. Set DOUBLEPAN_MYSQL_URL, DOUBLEPAN_MYSQL_USERNAME, and DOUBLEPAN_MYSQL_PASSWORD.";

    private final ObjectProvider<DataSource> dataSources;

    public DatabaseGateFilter(ObjectProvider<DataSource> dataSources) {
        this.dataSources = dataSources;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (path.startsWith("/api/") && dataSources.getIfAvailable() == null) {
            HttpErrors.write(response, HttpStatus.SERVICE_UNAVAILABLE.value(), "database_unavailable", MESSAGE);
            return;
        }
        chain.doFilter(request, response);
    }
}
