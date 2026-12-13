package org.tumsda.tdcmis.auth;

import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;

public record AppPrincipal(
        String id,
        String churchId,
        String username,
        String displayName,
        Collection<? extends GrantedAuthority> authorities) {
}