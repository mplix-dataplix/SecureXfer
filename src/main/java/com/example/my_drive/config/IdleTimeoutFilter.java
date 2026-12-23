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
    public static final String IDLE_EXPIRED= "app.idleExpired";
    /** Sent by dashboard cards that refresh by themselves: such a request is not the person doing something. */
    public static final String BACKGROUND_HEADER= "X-Background";

    private final long timeoutMillis;

    public IdleTimeoutFilter(Duration timeout) {
        this.timeoutMillis=timeout.toMillis();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)throws ServletException, IOException {
        
        boolean background=request.getHeader(BACKGROUND_HEADER)!=null;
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
                        request.setAttribute(IDLE_EXPIRED, Boolean.TRUE);
                        session.invalidate();
                    } 
                    else if(!background)
                        {
                        session.setAttribute(LAST_ACTIVE,now);      // a background refresh must not keep the session alive
                    }
                }
            } catch (IllegalStateException alreadyInvalidated) 
            {
                
            }
        }
        chain.doFilter(request,response);
    }

}