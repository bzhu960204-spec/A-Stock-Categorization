package com.stockcard.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "mv_fetch_log")
@NoArgsConstructor
public class MvFetchLog extends FetchLogBase {
}
