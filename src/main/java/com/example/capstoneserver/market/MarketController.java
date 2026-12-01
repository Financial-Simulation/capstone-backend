package com.example.capstoneserver.market;

import com.example.capstoneserver.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/market/refresh: 한국은행에서 금리를 지금 다시 받는다 (v1.8 데모 '지금 갱신' 버튼).
 * 공개 통계를 다시 읽기만 하고, 1분에 한 번만 실제로 받는다 (MarketRateService.refreshNow).
 */
@RestController
@RequestMapping("/api/market")
@RequiredArgsConstructor
public class MarketController {

    private final MarketRateService marketRateService;

    @PostMapping("/refresh")
    public ApiResponse<MarketRateService.RefreshResult> refresh() {
        return ApiResponse.onSuccess(marketRateService.refreshNow());
    }
}
