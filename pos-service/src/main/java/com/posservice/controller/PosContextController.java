package com.posservice.controller;

import com.posservice.dto.PosContextResponse;
import com.posservice.security.PosUserPrincipal;
import com.posservice.service.PosStoreContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/pos/context")
@RequiredArgsConstructor
public class PosContextController {

    private final PosStoreContextService posStoreContextService;

    @GetMapping
    public ResponseEntity<PosContextResponse> getCurrentPosContext(
            @AuthenticationPrincipal PosUserPrincipal principal,
            @RequestParam(required = false) Long storeId) {
        return ResponseEntity.ok(posStoreContextService.resolveContext(principal, storeId));
    }
}
