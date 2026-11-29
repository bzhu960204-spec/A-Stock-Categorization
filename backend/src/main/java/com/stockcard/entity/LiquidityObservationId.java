package com.stockcard.entity;

import java.io.Serializable;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LiquidityObservationId implements Serializable {
    private String seriesCode;
    private LocalDate obsDate;
}
