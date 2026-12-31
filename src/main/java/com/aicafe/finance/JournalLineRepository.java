package com.aicafe.finance;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
public interface JournalLineRepository extends JpaRepository<JournalLine,UUID>{}
