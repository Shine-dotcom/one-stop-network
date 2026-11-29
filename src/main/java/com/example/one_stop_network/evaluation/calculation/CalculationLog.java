package com.example.one_stop_network.evaluation.calculation;
import jakarta.persistence.*;
import java.time.Instant;
@Entity
@Table(name="evaluation_calculation_log")
public class CalculationLog {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
 @Column(nullable=false) public String kind;
 @Column(nullable=false) public String scopeKey;
 public String generation;
 public Long actorId;
 @Column(length=2000) public String message;
 public int attempt;
 public boolean administratorNotification;
 public boolean acknowledged;
 @Column(nullable=false) public Instant createdAt=Instant.now();
 public CalculationLog() { }
 public CalculationLog(String kind,String scope,String generation,int attempt,String message,boolean notifyAdmin) {
  this.kind=kind;this.scopeKey=scope;this.generation=generation;this.attempt=attempt;this.message=message;this.administratorNotification=notifyAdmin;
 }
}
