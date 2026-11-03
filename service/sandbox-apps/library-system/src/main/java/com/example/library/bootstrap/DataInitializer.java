package com.example.library.bootstrap;

import com.example.library.domain.Book;
import com.example.library.domain.Reader;
import com.example.library.repository.BookRepository;
import com.example.library.repository.ReaderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 一次性初始化：初始账号 admin/admin123（管理员）、reader/123456（读者）+ 示例图书。
 * 沙箱每次启动（数据库被重置后）都会重新写入，密码与账号恢复初始值。
 */
@Component
public class DataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    private final ReaderRepository readerRepository;
    private final BookRepository bookRepository;

    public DataInitializer(ReaderRepository readerRepository, BookRepository bookRepository) {
        this.readerRepository = readerRepository;
        this.bookRepository = bookRepository;
    }

    @Override
    public void run(String... args) {
        seedAccounts();
        seedBooks();
    }

    private void seedAccounts() {
        if (readerRepository.count() > 0) {
            return;
        }
        Reader admin = new Reader();
        admin.setUsername("admin");
        admin.setPassword("admin123");
        admin.setName("图书管理员");
        admin.setRole(Reader.ReaderRole.ADMIN);
        readerRepository.save(admin);

        Reader reader = new Reader();
        reader.setUsername("reader");
        reader.setPassword("123456");
        reader.setName("测试读者");
        reader.setRole(Reader.ReaderRole.READER);
        readerRepository.save(reader);
        log.info("图书系统初始账号：admin/admin123、reader/123456");
    }

    private void seedBooks() {
        if (bookRepository.count() > 0) {
            return;
        }
        List<Book> books = List.of(
                book("Java 编程思想", "Bruce Eckel", "9787111213826", "编程", 5),
                book("深入理解 Java 虚拟机", "周志明", "9787111641247", "编程", 4),
                book("Spring 实战（第6版）", "Craig Walls", "9787115589703", "编程", 3),
                book("算法导论", "Thomas H. Cormen", "9787111407010", "算法", 2),
                book("数据结构与算法分析", "Mark Allen Weiss", "9787111243410", "算法", 3),
                book("计算机网络：自顶向下方法", "James F. Kurose", "9787111614791", "网络", 4),
                book("操作系统概念", "Abraham Silberschatz", "9787040422584", "系统", 3),
                book("数据库系统概念", "Abraham Silberschatz", "9787111376616", "数据库", 3),
                book("设计模式：可复用面向对象软件的基础", "Erich Gamma", "9787111618577", "工程", 2),
                book("代码整洁之道", "Robert C. Martin", "9787115216879", "工程", 4),
                book("人月神话", "Frederick P. Brooks Jr.", "9787111236558", "工程", 2),
                book("三体", "刘慈欣", "9787536692930", "文学", 6));
        bookRepository.saveAll(books);
        log.info("图书系统示例图书 {} 本", books.size());
    }

    private Book book(String title, String author, String isbn, String category, int total) {
        Book b = new Book();
        b.setTitle(title);
        b.setAuthor(author);
        b.setIsbn(isbn);
        b.setCategory(category);
        b.setTotal(total);
        b.setAvailable(total);
        return b;
    }
}
