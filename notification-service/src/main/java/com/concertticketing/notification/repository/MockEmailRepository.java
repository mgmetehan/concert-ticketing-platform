package com.concertticketing.notification.repository;

import com.concertticketing.notification.entity.MockEmail;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface MockEmailRepository extends JpaRepository<MockEmail, Long> {

    boolean existsByEmailKey(String emailKey);

    List<MockEmail> findByEmailKeyStartingWithOrderByIdAsc(String prefix);
}
