package com.ironman.dto.money;

import java.util.List;

/** What went back to the customer for one order, and the credits for it. */
public record BackResponse(List<RefundResponse> refunds, List<CreditResponse> credits) {}
