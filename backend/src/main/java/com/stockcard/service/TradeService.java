package com.stockcard.service;

import com.stockcard.entity.Trade;
import com.stockcard.entity.TradeCategory;
import com.stockcard.repository.TradeCategoryRepository;
import com.stockcard.repository.TradeRepository;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class TradeService extends DocEntryService<Trade, TradeCategory> {

    private final TradeRepository tradeRepository;

    public TradeService(TradeCategoryRepository categoryRepository, TradeRepository tradeRepository) {
        super(categoryRepository, tradeRepository, TradeCategory::new, Trade::new);
        this.tradeRepository = tradeRepository;
    }

    @Override
    public List<Trade> getAll(Long categoryId) {
        if (categoryId != null) {
            return tradeRepository.findByCategoryIdOrderByCreatedAtDesc(categoryId);
        }
        return tradeRepository.findAllByOrderByCreatedAtDesc();
    }
}
