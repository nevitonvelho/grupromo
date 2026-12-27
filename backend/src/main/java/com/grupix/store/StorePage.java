package com.grupix.store;

import java.util.List;

/** Uma página da busca (a primeira é 1). */
public record StorePage(List<StoreProduct> items, int page, boolean hasNext) {
}
