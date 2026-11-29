package com.stockcard.controller;

import com.stockcard.dto.TradeDto;
import com.stockcard.entity.Trade;
import com.stockcard.entity.TradeCategory;
import com.stockcard.service.TradeService;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/trades")
public class TradeController extends DocEntryController<Trade, TradeCategory, TradeDto> {

    public TradeController(TradeService tradeService) {
        super(tradeService);
    }

    @Override
    protected TradeDto toDto(Trade trade) {
        return TradeDto.from(trade);
    }
}
