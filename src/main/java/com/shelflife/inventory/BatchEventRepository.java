package com.shelflife.inventory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Merchant-scoped, add-only access to batch history; there is no update or delete. */
public interface BatchEventRepository extends Repository<BatchEvent, UUID> {

    BatchEvent save(BatchEvent event);

    List<BatchEvent> findAllByMerchantIdAndBatchIdOrderBySeqAsc(UUID merchantId, UUID batchId);
}
