
package com.orderservice.client;

import java.util.List;

import com.orderservice.dto.OnlineStoreResponse;
import com.orderservice.security.FeignClientConfig;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(
        name = "store-service",
        configuration = FeignClientConfig.class
)
public interface StoreServiceClient {

    /*
     * Retrieve stores eligible for online fulfillment.
     *
     * The existing FeignClientConfig forwards the authenticated
     * customer's JWT to Store Service.
     */
    @GetMapping("/stores/online-eligible")
    List<OnlineStoreResponse> getOnlineEligibleStores();
}
