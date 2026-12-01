package com.example.my_drive.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Duration;


public class IdleTimeoutFilter extends OncePerRequestFilter {

    public static final String LAST_ACTIVE= "app.lastActiveAt";
    static final String PASSIVE_PATH= "/api/session/status";

    private final long timeoutMillis;

    public IdleTimeoutFilter(Duration timeout) {
        this.timeoutMillis=timeout.toMillis();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)throws ServletException, IOException {
        
        HttpSession session=request.getSession(false);
        if(session!=null) 
            {
            try 
            {
                if(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)!=null) {
                    long now=System.currentTimeMillis();
                    Long last=(Long) session.getAttribute(LAST_ACTIVE);
                    if(last!=null && now-last >=timeoutMillis)
                         {
                        session.invalidate();
                    } 
                    else if(last==null || !PASSIVE_PATH.equals(request.getServletPath())) 
                        {
                        session.setAttribute(LAST_ACTIVE,now);
                    }
                }
            } catch (IllegalStateException alreadyInvalidated) 
            {
                
            }
        }
        chain.doFilter(request,response);
    }

    public static long remainingSeconds(HttpSession session,long timeoutMinutes) {
        if(session==null) 
            {
            return 0;
        }

        try 
        {
            Object value=session.getAttribute(LAST_ACTIVE);
            long last=value instanceof Long l ? l : System.currentTimeMillis();
            long left=Duration.ofMinutes(timeoutMinutes).toMillis() - (System.currentTimeMillis()-last);
            return Math.max(0, left/1000);
        } 
        catch(IllegalStateException invalidated) 
        {
            return 0;
        }
    }
}