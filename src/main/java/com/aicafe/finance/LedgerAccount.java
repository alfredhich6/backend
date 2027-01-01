package com.aicafe.finance;

import jakarta.persistence.*;
import com.aicafe.orders.BooleanToIntegerConverter;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name="ledger_accounts")
public class LedgerAccount {
    @Id private UUID id;
    @Column(name="account_code",nullable=false,unique=true,length=32) private String accountCode;
    @Column(nullable=false,length=120) private String name;
    @Column(name="account_type",nullable=false,length=16) private String accountType;
    @Column(name="normal_balance",nullable=false,length=6) private String normalBalance;
    @Column(length=3) private String currency;
    @Convert(converter=BooleanToIntegerConverter.class) @Column(name="system_account",nullable=false) private boolean systemAccount;
    @Convert(converter=BooleanToIntegerConverter.class) @Column(nullable=false) private boolean active;
    @Convert(converter=InstantStringConverter.class) @Column(name="created_at",nullable=false) private Instant createdAt;
    @Column(name="created_by",nullable=false,length=100) private String createdBy;
    @Convert(converter=InstantStringConverter.class) @Column(name="updated_at",nullable=false) private Instant updatedAt;
    @Column(name="updated_by",nullable=false,length=100) private String updatedBy;
    protected LedgerAccount() {}
    public LedgerAccount(String code,String name,String type,String normal,String currency,String actor) {
        this.id=UUID.randomUUID(); this.accountCode=code.trim().toUpperCase(); this.name=name.trim();
        this.accountType=type; this.normalBalance=normal; this.currency=currency==null?null:currency.trim().toUpperCase();
        this.systemAccount=false; this.active=true; this.createdAt=Instant.now(); this.createdBy=actor;
        this.updatedAt=this.createdAt; this.updatedBy=actor;
    }
    public void update(String name,String currency,String actor) {
        if(systemAccount) throw new IllegalStateException("System accounts cannot be edited");
        this.name=name.trim(); this.currency=currency==null?null:currency.trim().toUpperCase();
        this.updatedAt=Instant.now(); this.updatedBy=actor;
    }
    public void deactivate(String actor) {
        if(systemAccount) throw new IllegalStateException("System accounts cannot be deactivated");
        this.active=false; this.updatedAt=Instant.now(); this.updatedBy=actor;
    }
    public UUID getId(){return id;} public String getAccountCode(){return accountCode;}
    public String getName(){return name;} public String getAccountType(){return accountType;}
    public String getNormalBalance(){return normalBalance;} public String getCurrency(){return currency;}
    public boolean isSystemAccount(){return systemAccount;} public boolean isActive(){return active;}
    public Instant getCreatedAt(){return createdAt;} public String getCreatedBy(){return createdBy;}
    public Instant getUpdatedAt(){return updatedAt;} public String getUpdatedBy(){return updatedBy;}
}
