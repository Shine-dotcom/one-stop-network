package com.example.one_stop_network.evaluation.calculation;
import jakarta.persistence.*;
@Entity
@Table(name="evaluation_calculation_head")
public class CalculationHead {
 @Id @Column(length=180) public String scopeKey;
 public String generation;
 @Version public Long version;
 public CalculationHead() { }
 public CalculationHead(String key) { scopeKey=key; }
}
