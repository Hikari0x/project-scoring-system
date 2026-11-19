package com.example.library.repository;

import com.example.library.domain.Book;
import com.example.library.domain.BorrowRecord;
import com.example.library.domain.Reader;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BorrowRecordRepository extends JpaRepository<BorrowRecord, Long> {

    List<BorrowRecord> findByReaderIdOrderByIdDesc(Long readerId);

    List<BorrowRecord> findByOrderByIdDesc();

    List<BorrowRecord> findByStatusAndTypeOrderByDueDateAsc(
            BorrowRecord.RecordStatus status, BorrowRecord.BorrowType type);

    long countByStatus(BorrowRecord.RecordStatus status);

    long countByReaderIdAndStatusAndType(Long readerId, BorrowRecord.RecordStatus status, BorrowRecord.BorrowType type);

    long countByBookIdAndStatus(Long bookId, BorrowRecord.RecordStatus status);
}
