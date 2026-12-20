package com.hui.signaldeck.model.entity;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;
import java.time.LocalDate;

@Data
@Table("selection_run")
public class SelectionRun {
    @Id private String id;
    private String board;
    private LocalDate tradeDay;
    private String strategy;
    private String state;
    private String publishedKey;
    private String summaryJson;
}
