package com.example.taskmanager;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Cevaba "beni hangi kopya karşıladı" bilgisini ekler. Load balancer'ı gözle görmek için.
@Component
public class InstanceHeaderFilter extends OncePerRequestFilter {

    private final String instance;

    public InstanceHeaderFilter(@Value("${HOSTNAME:local}") String instance) {
        this.instance = instance;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("X-Instance", instance);
        chain.doFilter(request, response);
    }
}
