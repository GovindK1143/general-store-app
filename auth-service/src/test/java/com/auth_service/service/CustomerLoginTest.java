package com.auth_service.service;

import com.auth_service.model.Role;
import com.auth_service.model.User;
import com.auth_service.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerLoginTest {
    private final AuthUserCacheService cache=mock(AuthUserCacheService.class);
    private final PasswordEncoder encoder=mock(PasswordEncoder.class);
    private final AuthService auth=new AuthService(mock(UserRepository.class),encoder,cache);

    @ParameterizedTest
    @EnumSource(value=Role.class,names={"STORE_EMPLOYEE","STORE_MANAGER","ADMIN"})
    void evenCachedStaffCannotUseCustomerLoginOrOtp(Role role) {
        User u=new User();
        u.setRole(role);
        when(cache.findUserByEmail("test@example.test")).thenReturn(u);
        when(cache.findUserByMobile("1234567890")).thenReturn(u);
        assertNull(auth.authenticate("test@example.test","example"));
        assertNull(auth.authenticate("1234567890","example"));
        verifyNoInteractions(encoder);
        assertThrows(UsernameNotFoundException.class,()->
                new CustomUserDetailsService(cache).loadUserByUsername("test@example.test"));
        StringRedisTemplate redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> ops=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get("auth:otp:1234567890")).thenReturn("123456");
        assertNull(new OtpService(redis,cache).verifyOtp("1234567890","123456"));
    }

    @Test void acceptsACustomer() {
        User u=new User();
        u.setRole(Role.CUSTOMER);
        u.setPassword("hash");
        when(cache.findUserByEmail("test@example.test")).thenReturn(u);
        when(encoder.matches("example","hash")).thenReturn(true);
        assertSame(u,auth.authenticate("test@example.test","example"));
    }
}
