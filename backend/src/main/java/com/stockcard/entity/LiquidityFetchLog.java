package com.stockcard.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "liquidity_fetch_log")
@NoArgsConstructor
public class LiquidityFetchLog extends FetchLogBase {
}
