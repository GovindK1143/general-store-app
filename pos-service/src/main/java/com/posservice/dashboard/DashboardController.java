package com.posservice.dashboard;

import com.posservice.security.PosUserPrincipal;
import java.time.LocalDate;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/pos/dashboard")
@RequiredArgsConstructor
public class DashboardController {
    private final DashboardScope access;
    private final DashboardService reports;
    private final DrawerService drawer;
    private final DashboardUpdates updates;

    @GetMapping
    public Map<String,Object> data(@AuthenticationPrincipal PosUserPrincipal user,
            @RequestParam LocalDate from,@RequestParam LocalDate to,
            @RequestParam(required=false) Long storeId, @RequestParam(required=false) Long employeeId,
            @RequestParam(defaultValue="ALL") String channel,@RequestParam(defaultValue="ALL") String method) {
        return reports.snapshot(access.resolve(user,storeId,employeeId),from,to,channel,method);
    }

    @GetMapping("/orders/{channel}/{id}")
    public Map<String,Object> detail(@AuthenticationPrincipal PosUserPrincipal user,
            @PathVariable String channel,@PathVariable long id) {
        return reports.detail(access.resolve(user,null,null),channel,id);
    }

    @PostMapping("/orders/{channel}/{id}/refund-confirmations")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirm(@AuthenticationPrincipal PosUserPrincipal user,@PathVariable String channel,
            @PathVariable long id,@RequestBody DashboardService.Confirmation body) {
        reports.confirm(access.resolve(user,null,null),channel,id,body);
    }

    @PostMapping("/drawer")
    public Map<String,Object> shift(@AuthenticationPrincipal PosUserPrincipal user,@RequestBody DrawerService.Action body) {
        return drawer.act(access.resolve(user,null,null),body);
    }

    @GetMapping(value="/events",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal PosUserPrincipal user) {
        access.resolve(user,null,null);
        return updates.subscribe();
    }

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String,String> duplicate() {
        return Map.of("message","Already recorded. Refresh to verify the original entry.");
    }
}
