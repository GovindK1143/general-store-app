package com.storeservice.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.storeservice.model.Store;
import com.storeservice.model.StoreStatus;

@Repository
public interface StoreRepository extends JpaRepository<Store, Long> {

    Optional<Store> findByStoreCodeIgnoreCase(String storeCode);

    boolean existsByStoreCodeIgnoreCase(String storeCode);

    List<Store> findByStatusOrderByStoreNameAsc(
            StoreStatus status
    );

    List<Store> findAllByOrderByCreatedAtDesc();

    /*
     * Lock the store row while generating the next employee code.
     * Concurrent employee creation for the same store is serialized.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Store s WHERE s.id = :storeId")
    Optional<Store> findByIdForUpdate(
            @Param("storeId") Long storeId
    );

    List<Store>
    findByStatusAndOnlineFulfillmentEnabledTrueAndLatitudeIsNotNullAndLongitudeIsNotNullOrderByStoreNameAsc(
            StoreStatus status
    );
}