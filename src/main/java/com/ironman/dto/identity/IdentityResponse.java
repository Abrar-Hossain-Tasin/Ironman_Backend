package com.ironman.dto.identity;

import com.ironman.dto.pricing.ChangeResponse;
import java.util.List;

public record IdentityResponse(ShopResponse shop, List<ChangeResponse> changes) {}
