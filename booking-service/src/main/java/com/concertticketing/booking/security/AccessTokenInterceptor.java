package com.concertticketing.booking.security;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.security.TokenSigner;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Hold isteği için waiting room'dan alınmış geçerli {@code accessToken} ister: imza, süre, kullanıcı ve etkinlik
 * eşleşmeli. Yoksa ya da uyuşmuyorsa 401 (kuyruğu atlayan doğrudan çağrılar reddedilir).
 */
public class AccessTokenInterceptor implements HandlerInterceptor {

    public static final String HEADER = "X-Access-Token";

    private final TokenSigner signer;

    public AccessTokenInterceptor(TokenSigner signer) {
        this.signer = signer;
    }

    @Override
    @SuppressWarnings("unchecked")
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Map<String, Object> claims = signer.verify(request.getHeader(HEADER));
        Map<String, String> pathVars = (Map<String, String>) request.getAttribute(
                HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String userId = request.getHeader(ApiHeaders.USER_ID);
        boolean matches = "access".equals(claims.get("typ"))
                && userId != null && userId.equals(claims.get("sub"))
                && pathVars != null && String.valueOf(claims.get("eid")).equals(pathVars.get("eventId"));
        if (!matches) {
            throw new UnauthorizedException("Access token does not match this user or event");
        }
        return true;
    }
}
