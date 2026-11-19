package com.example.library.web;

import com.example.library.domain.Book;
import com.example.library.domain.BorrowRecord;
import com.example.library.domain.Reader;
import com.example.library.repository.BookRepository;
import com.example.library.repository.BorrowRecordRepository;
import com.example.library.repository.ReaderRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

/**
 * 文字版交互式图书管理系统（纯服务端渲染，表格/表单，轻量抗并发）：
 * 登录/登出、图书检索、借阅/归还、预约、我的借阅、逾期提醒、读者管理、统计报表。
 */
@Controller
public class PageController {

    private static final int BORROW_DAYS = 14;

    private final ReaderRepository readerRepository;
    private final BookRepository bookRepository;
    private final BorrowRecordRepository recordRepository;

    public PageController(ReaderRepository readerRepository,
                          BookRepository bookRepository,
                          BorrowRecordRepository recordRepository) {
        this.readerRepository = readerRepository;
        this.bookRepository = bookRepository;
        this.recordRepository = recordRepository;
    }

    // ---------- 登录 ----------

    @GetMapping("/")
    public String index(HttpSession session) {
        Reader me = current(session);
        if (me == null) {
            return "redirect:/login";
        }
        return me.getRole() == Reader.ReaderRole.ADMIN ? "redirect:/admin" : "redirect:/books";
    }

    @GetMapping("/login")
    @org.springframework.web.bind.annotation.ResponseBody
    public String loginPage(HttpSession session) {
        if (current(session) != null) {
            return "redirect:/";
        }
        return page("登录",
                "<div class='card' style='max-width:420px;margin:40px auto'>"
                        + "<h2>图书管理系统 · 登录</h2>"
                        + "<p class='muted'>初始账号：admin/admin123（管理员）、reader/123456（读者）</p>"
                        + "<form method='post' action='/login'>"
                        + "<label>账号</label><input name='username' required>"
                        + "<label>密码</label><input type='password' name='password' required>"
                        + "<button type='submit'>登录</button>"
                        + "</form></div>");
    }

    @PostMapping("/login")
    public String login(@RequestParam String username, @RequestParam String password,
                        HttpSession session) {
        Reader reader = readerRepository.findByUsername(username.trim()).orElse(null);
        if (reader == null || !reader.getPassword().equals(password)) {
            return redirectWith("/login", "账号或密码错误");
        }
        session.setAttribute("readerId", reader.getId());
        return "redirect:/";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session) {
        session.invalidate();
        return redirectWith("/login", "已退出登录");
    }

    // ---------- 读者端 ----------

    @GetMapping("/books")
    @org.springframework.web.bind.annotation.ResponseBody
    public String books(@RequestParam(required = false) String q,
                        @RequestParam(required = false) String cat,
                        HttpSession session) {
        Reader me = require(session);
        List<Book> books;
        if (q != null && !q.isBlank()) {
            books = bookRepository
                    .findByTitleContainingIgnoreCaseOrAuthorContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                            q.trim(), q.trim(), q.trim());
        } else if (cat != null && !cat.isBlank()) {
            books = bookRepository.findByCategoryContainingIgnoreCase(cat.trim());
        } else {
            books = bookRepository.findByOrderByCategoryAscIdAsc();
        }

        StringBuilder rows = new StringBuilder();
        for (Book b : books) {
            boolean reserved = recordRepository
                    .countByReaderIdAndStatusAndType(me.getId(), BorrowRecord.RecordStatus.ACTIVE, BorrowRecord.BorrowType.RESERVE) > 0
                    && recordRepository.findByReaderIdOrderByIdDesc(me.getId()).stream()
                    .anyMatch(r -> r.getType() == BorrowRecord.BorrowType.RESERVE
                            && r.getStatus() == BorrowRecord.RecordStatus.ACTIVE
                            && r.getBook().getId().equals(b.getId()));
            boolean borrowed = recordRepository.findByReaderIdOrderByIdDesc(me.getId()).stream()
                    .anyMatch(r -> r.getType() == BorrowRecord.BorrowType.BORROW
                            && r.getStatus() == BorrowRecord.RecordStatus.ACTIVE
                            && r.getBook().getId().equals(b.getId()));
            String actions;
            if (borrowed) {
                actions = "<span class='tag'>已借</span>";
            } else if (b.getAvailable() > 0) {
                actions = "<form method='post' action='/books/" + b.getId() + "/borrow' style='display:inline'>"
                        + "<button type='submit'>借阅</button></form>";
            } else if (reserved) {
                actions = "<span class='tag'>已预约</span>";
            } else {
                actions = "<form method='post' action='/books/" + b.getId() + "/reserve' style='display:inline'>"
                        + "<button type='submit'>预约</button></form>";
            }
            rows.append("<tr><td>").append(b.getId()).append("</td><td>").append(esc(b.getTitle()))
                    .append("</td><td>").append(esc(b.getAuthor())).append("</td><td>").append(esc(b.getCategory()))
                    .append("</td><td>").append(b.getAvailable()).append("/").append(b.getTotal())
                    .append("</td><td>").append(actions).append("</td></tr>");
        }

        return page("图书检索", nav(me)
                + "<div class='card'><h2>图书检索</h2>"
                + "<form method='get' action='/books' style='display:flex;gap:8px'>"
                + "<input name='q' placeholder='书名 / 作者 / 分类' style='flex:1'>"
                + "<button type='submit'>搜索</button>"
                + "<a href='/books' class='btn'>全部</a></form></div>"
                + "<div class='card'><table><thead><tr><th>ID</th><th>书名</th><th>作者</th>"
                + "<th>分类</th><th>可借/总量</th><th>操作</th></tr></thead><tbody>" + rows + "</tbody></table></div>");
    }

    @PostMapping("/books/{id}/borrow")
    public String borrow(@PathVariable Long id, HttpSession session) {
        Reader me = require(session);
        Book book = bookRepository.findById(id).orElse(null);
        if (book == null) {
            return redirectWith("/books", "图书不存在");
        }
        // 已预约 → 预约转借阅
        BorrowRecord activeReserve = recordRepository.findByReaderIdOrderByIdDesc(me.getId()).stream()
                .filter(r -> r.getType() == BorrowRecord.BorrowType.RESERVE
                        && r.getStatus() == BorrowRecord.RecordStatus.ACTIVE
                        && r.getBook().getId().equals(id))
                .findFirst().orElse(null);
        if (book.getAvailable() <= 0) {
            return redirectWith("/books", "库存不足，可先预约");
        }
        if (activeReserve != null) {
            activeReserve.setType(BorrowRecord.BorrowType.BORROW);
            activeReserve.setBorrowDate(LocalDate.now());
            activeReserve.setDueDate(LocalDate.now().plusDays(BORROW_DAYS));
            recordRepository.save(activeReserve);
        } else {
            BorrowRecord rec = new BorrowRecord();
            rec.setBook(book);
            rec.setReader(me);
            rec.setType(BorrowRecord.BorrowType.BORROW);
            rec.setDueDate(LocalDate.now().plusDays(BORROW_DAYS));
            recordRepository.save(rec);
        }
        book.setAvailable(book.getAvailable() - 1);
        bookRepository.save(book);
        return redirectWith("/mine", "借阅成功，期限 " + BORROW_DAYS + " 天");
    }

    @PostMapping("/books/{id}/reserve")
    public String reserve(@PathVariable Long id, HttpSession session) {
        Reader me = require(session);
        Book book = bookRepository.findById(id).orElse(null);
        if (book == null) {
            return redirectWith("/books", "图书不存在");
        }
        BorrowRecord rec = new BorrowRecord();
        rec.setBook(book);
        rec.setReader(me);
        rec.setType(BorrowRecord.BorrowType.RESERVE);
        rec.setDueDate(null);
        recordRepository.save(rec);
        return redirectWith("/books", "预约成功，有库存后可在“我的借阅”转借阅");
    }

    @GetMapping("/mine")
    @org.springframework.web.bind.annotation.ResponseBody
    public String mine(HttpSession session) {
        Reader me = require(session);
        List<BorrowRecord> records = recordRepository.findByReaderIdOrderByIdDesc(me.getId());
        StringBuilder rows = new StringBuilder();
        for (BorrowRecord r : records) {
            String state;
            if (r.getStatus() == BorrowRecord.RecordStatus.RETURNED) {
                state = "<span class='tag'>已归还 " + r.getReturnDate() + "</span>";
            } else if (r.getType() == BorrowRecord.BorrowType.RESERVE) {
                state = "<span class='tag blue'>预约中</span>"
                        + (r.getBook().getAvailable() > 0
                        ? "<form method='post' action='/books/" + r.getBook().getId() + "/borrow' style='display:inline'>"
                        + "<button type='submit'>转借阅</button></form>"
                        : "");
            } else if (r.isOverdue()) {
                state = "<span class='tag red'>已逾期</span>"
                        + "<form method='post' action='/records/" + r.getId() + "/return' style='display:inline'>"
                        + "<button type='submit'>归还</button></form>";
            } else {
                state = "<span class='tag green'>借阅中</span>"
                        + "<form method='post' action='/records/" + r.getId() + "/return' style='display:inline'>"
                        + "<button type='submit'>归还</button></form>";
            }
            rows.append("<tr><td>").append(r.getId()).append("</td><td>").append(esc(r.getBook().getTitle()))
                    .append("</td><td>").append(r.getBorrowDate()).append("</td><td>")
                    .append(r.getDueDate() == null ? "-" : r.getDueDate()).append("</td><td>").append(state)
                    .append("</td></tr>");
        }
        long overdue = records.stream().filter(BorrowRecord::isOverdue).count();
        return page("我的借阅", nav(me)
                + (overdue > 0 ? "<div class='alert'>你有 " + overdue + " 本图书已逾期，请尽快归还</div>" : "")
                + "<div class='card'><table><thead><tr><th>ID</th><th>书名</th><th>借阅日期</th>"
                + "<th>应还日期</th><th>状态</th></tr></thead><tbody>" + rows + "</tbody></table></div>");
    }

    @PostMapping("/records/{id}/return")
    public String returnBook(@PathVariable Long id, HttpSession session) {
        Reader me = require(session);
        BorrowRecord rec = recordRepository.findById(id).orElse(null);
        if (rec == null || !rec.getReader().getId().equals(me.getId())) {
            return redirectWith("/mine", "记录不存在");
        }
        if (rec.getStatus() == BorrowRecord.RecordStatus.ACTIVE && rec.getType() == BorrowRecord.BorrowType.BORROW) {
            Book book = rec.getBook();
            book.setAvailable(Math.min(book.getTotal(), book.getAvailable() + 1));
            bookRepository.save(book);
        }
        rec.setStatus(BorrowRecord.RecordStatus.RETURNED);
        rec.setReturnDate(LocalDate.now());
        recordRepository.save(rec);
        return redirectWith("/mine", "归还成功");
    }

    // ---------- 管理端 ----------

    @GetMapping("/admin")
    @org.springframework.web.bind.annotation.ResponseBody
    public String admin(HttpSession session) {
        Reader me = requireAdmin(session);
        long books = bookRepository.count();
        long totalCopies = bookRepository.findAll().stream().mapToInt(Book::getTotal).sum();
        long activeBorrows = recordRepository.countByStatus(BorrowRecord.RecordStatus.ACTIVE);
        long readers = readerRepository.count();
        long overdue = recordRepository.findByStatusAndTypeOrderByDueDateAsc(
                        BorrowRecord.RecordStatus.ACTIVE, BorrowRecord.BorrowType.BORROW).stream()
                .filter(BorrowRecord::isOverdue).count();
        return page("管理首页", nav(me)
                + "<div class='card'><h2>统计报表</h2><table><tbody>"
                + "<tr><td>图书种数</td><td>" + books + "</td></tr>"
                + "<tr><td>馆藏总册数</td><td>" + totalCopies + "</td></tr>"
                + "<tr><td>在借记录</td><td>" + activeBorrows + "</td></tr>"
                + "<tr><td>读者数</td><td>" + readers + "</td></tr>"
                + "<tr><td>逾期未还</td><td>" + overdue + "</td></tr>"
                + "</tbody></table></div>");
    }

    @GetMapping("/admin/books")
    @org.springframework.web.bind.annotation.ResponseBody
    public String adminBooks(@RequestParam(required = false) String q, HttpSession session) {
        Reader me = requireAdmin(session);
        List<Book> books = (q != null && !q.isBlank())
                ? bookRepository.findByTitleContainingIgnoreCaseOrAuthorContainingIgnoreCaseOrCategoryContainingIgnoreCase(
                        q.trim(), q.trim(), q.trim())
                : bookRepository.findByOrderByCategoryAscIdAsc();
        StringBuilder rows = new StringBuilder();
        for (Book b : books) {
            long active = recordRepository.countByBookIdAndStatus(b.getId(), BorrowRecord.RecordStatus.ACTIVE);
            rows.append("<tr><td>").append(b.getId()).append("</td><td>").append(esc(b.getTitle()))
                    .append("</td><td>").append(esc(b.getAuthor())).append("</td><td>").append(esc(b.getCategory()))
                    .append("</td><td>").append(b.getAvailable()).append("/").append(b.getTotal())
                    .append("</td><td>").append(active).append("</td><td>")
                    .append("<a href='/admin/books/" + b.getId() + "/edit' class='btn'>编辑</a> ")
                    .append("<form method='post' action='/admin/books/" + b.getId() + "/delete' style='display:inline'>"
                            + "<button type='submit' class='danger'>删除</button></form>")
                    .append("</td></tr>");
        }
        return page("图书管理", nav(me)
                + "<div class='card'><h2>新增图书</h2>"
                + "<form method='post' action='/admin/books' style='display:grid;grid-template-columns:repeat(6,1fr);gap:8px'>"
                + "<input name='title' placeholder='书名' required>"
                + "<input name='author' placeholder='作者' required>"
                + "<input name='isbn' placeholder='ISBN' required>"
                + "<input name='category' placeholder='分类' required>"
                + "<input name='total' type='number' min='1' value='3' required>"
                + "<button type='submit'>添加</button></form></div>"
                + "<div class='card'><h2>图书列表</h2>"
                + "<form method='get' action='/admin/books' style='display:flex;gap:8px'>"
                + "<input name='q' placeholder='搜索' style='flex:1'><button type='submit'>搜索</button></form>"
                + "<table><thead><tr><th>ID</th><th>书名</th><th>作者</th><th>分类</th>"
                + "<th>可借/总量</th><th>在借</th><th>操作</th></tr></thead><tbody>" + rows + "</tbody></table></div>");
    }

    @PostMapping("/admin/books")
    public String createBook(@RequestParam String title, @RequestParam String author,
                             @RequestParam String isbn, @RequestParam String category,
                             @RequestParam int total, HttpSession session) {
        requireAdmin(session);
        Book b = new Book();
        b.setTitle(title.trim());
        b.setAuthor(author.trim());
        b.setIsbn(isbn.trim());
        b.setCategory(category.trim());
        b.setTotal(Math.max(1, total));
        b.setAvailable(Math.max(1, total));
        bookRepository.save(b);
        return redirectWith("/admin/books", "图书已添加");
    }

    @GetMapping("/admin/books/{id}/edit")
    @org.springframework.web.bind.annotation.ResponseBody
    public String editBookPage(@PathVariable Long id, HttpSession session) {
        Reader me = requireAdmin(session);
        Book b = bookRepository.findById(id).orElse(null);
        if (b == null) {
            return redirectWith("/admin/books", "图书不存在");
        }
        return page("编辑图书", nav(me)
                + "<div class='card' style='max-width:520px'><h2>编辑图书 #" + b.getId() + "</h2>"
                + "<form method='post' action='/admin/books/" + b.getId() + "/edit'>"
                + "<label>书名</label><input name='title' value='" + esc(b.getTitle()) + "' required>"
                + "<label>作者</label><input name='author' value='" + esc(b.getAuthor()) + "' required>"
                + "<label>ISBN</label><input name='isbn' value='" + esc(b.getIsbn()) + "' required>"
                + "<label>分类</label><input name='category' value='" + esc(b.getCategory()) + "' required>"
                + "<label>总册数</label><input type='number' name='total' min='1' value='" + b.getTotal() + "' required>"
                + "<button type='submit'>保存</button>"
                + "<a href='/admin/books' class='btn'>返回</a></form></div>");
    }

    @PostMapping("/admin/books/{id}/edit")
    public String updateBook(@PathVariable Long id, @RequestParam String title,
                             @RequestParam String author, @RequestParam String isbn,
                             @RequestParam String category, @RequestParam int total,
                             HttpSession session) {
        requireAdmin(session);
        Book b = bookRepository.findById(id).orElse(null);
        if (b == null) {
            return redirectWith("/admin/books", "图书不存在");
        }
        int newTotal = Math.max(1, total);
        b.setTitle(title.trim());
        b.setAuthor(author.trim());
        b.setIsbn(isbn.trim());
        b.setCategory(category.trim());
        b.setAvailable(Math.max(0, b.getAvailable() + (newTotal - b.getTotal())));
        b.setTotal(newTotal);
        bookRepository.save(b);
        return redirectWith("/admin/books", "图书已更新");
    }

    @PostMapping("/admin/books/{id}/delete")
    public String deleteBook(@PathVariable Long id, HttpSession session) {
        requireAdmin(session);
        Book b = bookRepository.findById(id).orElse(null);
        if (b == null) {
            return redirectWith("/admin/books", "图书不存在");
        }
        if (recordRepository.countByBookIdAndStatus(b.getId(), BorrowRecord.RecordStatus.ACTIVE) > 0) {
            return redirectWith("/admin/books", "存在在借/预约记录，不可删除");
        }
        bookRepository.delete(b);
        return redirectWith("/admin/books", "图书已删除");
    }

    @GetMapping("/admin/readers")
    @org.springframework.web.bind.annotation.ResponseBody
    public String readers(HttpSession session) {
        Reader me = requireAdmin(session);
        List<Reader> readers = readerRepository.findAll();
        StringBuilder rows = new StringBuilder();
        for (Reader r : readers) {
            long active = recordRepository.countByReaderIdAndStatusAndType(
                    r.getId(), BorrowRecord.RecordStatus.ACTIVE, BorrowRecord.BorrowType.BORROW);
            rows.append("<tr><td>").append(r.getId()).append("</td><td>").append(esc(r.getUsername()))
                    .append("</td><td>").append(esc(r.getName())).append("</td><td>")
                    .append(r.getRole() == Reader.ReaderRole.ADMIN ? "管理员" : "读者")
                    .append("</td><td>").append(active).append("</td></tr>");
        }
        return page("读者管理", nav(me)
                + "<div class='card'><h2>新增读者</h2>"
                + "<form method='post' action='/admin/readers' style='display:flex;gap:8px'>"
                + "<input name='username' placeholder='账号（≤20字符）' required>"
                + "<input name='password' placeholder='密码（4-20字符）' required>"
                + "<input name='name' placeholder='姓名' required>"
                + "<button type='submit'>添加</button></form></div>"
                + "<div class='card'><table><thead><tr><th>ID</th><th>账号</th><th>姓名</th>"
                + "<th>角色</th><th>在借</th></tr></thead><tbody>" + rows + "</tbody></table></div>");
    }

    @PostMapping("/admin/readers")
    public String createReader(@RequestParam String username, @RequestParam String password,
                               @RequestParam String name, HttpSession session) {
        requireAdmin(session);
        String u = username.trim();
        if (u.length() > 20 || password.length() < 4 || password.length() > 20) {
            return redirectWith("/admin/readers", "账号≤20字符，密码4-20字符");
        }
        if (readerRepository.findByUsername(u).isPresent()) {
            return redirectWith("/admin/readers", "账号已存在");
        }
        Reader r = new Reader();
        r.setUsername(u);
        r.setPassword(password);
        r.setName(name.trim());
        readerRepository.save(r);
        return redirectWith("/admin/readers", "读者已添加");
    }

    @GetMapping("/admin/records")
    @org.springframework.web.bind.annotation.ResponseBody
    public String records(@RequestParam(required = false) String type, HttpSession session) {
        Reader me = requireAdmin(session);
        List<BorrowRecord> records = recordRepository.findByOrderByIdDesc();
        StringBuilder rows = new StringBuilder();
        for (BorrowRecord r : records) {
            if ("overdue".equals(type) && !r.isOverdue()) {
                continue;
            }
            String state;
            if (r.getStatus() == BorrowRecord.RecordStatus.RETURNED) {
                state = "<span class='tag'>已归还</span>";
            } else if (r.getType() == BorrowRecord.BorrowType.RESERVE) {
                state = "<span class='tag blue'>预约中</span>";
            } else if (r.isOverdue()) {
                state = "<span class='tag red'>已逾期</span>";
            } else {
                state = "<span class='tag green'>借阅中</span>";
            }
            rows.append("<tr><td>").append(r.getId()).append("</td><td>").append(esc(r.getReader().getName()))
                    .append("</td><td>").append(esc(r.getBook().getTitle())).append("</td><td>")
                    .append(r.getType() == BorrowRecord.BorrowType.BORROW ? "借阅" : "预约")
                    .append("</td><td>").append(r.getBorrowDate()).append("</td><td>")
                    .append(r.getDueDate() == null ? "-" : r.getDueDate()).append("</td><td>").append(state)
                    .append("</td></tr>");
        }
        return page("借阅记录", nav(me)
                + "<div class='card'><h2>借阅/预约记录</h2>"
                + "<a href='/admin/records' class='btn'>全部</a> "
                + "<a href='/admin/records?type=overdue' class='btn'>只看逾期</a>"
                + "<table><thead><tr><th>ID</th><th>读者</th><th>书名</th><th>类型</th>"
                + "<th>借阅日期</th><th>应还日期</th><th>状态</th></tr></thead><tbody>" + rows + "</tbody></table></div>");
    }

    // ---------- 工具 ----------

    private Reader current(HttpSession session) {
        Object id = session.getAttribute("readerId");
        if (id == null) {
            return null;
        }
        return readerRepository.findById((Long) id).orElse(null);
    }

    private Reader require(HttpSession session) {
        Reader me = current(session);
        if (me == null) {
            throw new UnauthorizedException();
        }
        return me;
    }

    private Reader requireAdmin(HttpSession session) {
        Reader me = require(session);
        if (me.getRole() != Reader.ReaderRole.ADMIN) {
            throw new ForbiddenException();
        }
        return me;
    }

    private String nav(Reader me) {
        if (me.getRole() == Reader.ReaderRole.ADMIN) {
            return "<div class='nav'>"
                    + "<a href='/admin'>首页</a>"
                    + "<a href='/admin/books'>图书管理</a>"
                    + "<a href='/admin/readers'>读者管理</a>"
                    + "<a href='/admin/records'>借阅记录</a>"
                    + "<span class='spacer'></span>"
                    + "<span>管理员：" + esc(me.getName()) + "</span>"
                    + "<form method='post' action='/logout' style='display:inline'><button type='submit'>退出</button></form>"
                    + "</div>";
        }
        return "<div class='nav'>"
                + "<a href='/books'>图书检索</a>"
                + "<a href='/mine'>我的借阅</a>"
                + "<span class='spacer'></span>"
                + "<span>读者：" + esc(me.getName()) + "</span>"
                + "<form method='post' action='/logout' style='display:inline'><button type='submit'>退出</button></form>"
                + "</div>";
    }

    private String redirectWith(String path, String msg) {
        return "redirect:" + path + "?msg=" + java.net.URLEncoder.encode(msg, java.nio.charset.StandardCharsets.UTF_8);
    }

    private String page(String title, String body) {
        return "<!DOCTYPE html><html lang='zh'><head><meta charset='UTF-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>" + esc(title) + " · 图书管理系统</title><style>"
                + "body{font-family:-apple-system,'PingFang SC',sans-serif;background:#f4f6f8;margin:0;color:#1f2937}"
                + ".nav{display:flex;gap:16px;align-items:center;background:#111827;color:#fff;padding:12px 24px;flex-wrap:wrap}"
                + ".nav a{color:#e5e7eb;text-decoration:none}.nav a:hover{color:#fff}.spacer{flex:1}"
                + ".card{background:#fff;border-radius:10px;padding:20px;margin:20px auto;max-width:1000px;box-shadow:0 1px 3px rgba(0,0,0,.08)}"
                + "table{width:100%;border-collapse:collapse;font-size:14px}"
                + "th,td{padding:8px 10px;border-bottom:1px solid #e5e7eb;text-align:left}"
                + "th{background:#f9fafb;font-weight:600}"
                + "input,select{padding:7px 10px;border:1px solid #d1d5db;border-radius:6px;font-size:14px}"
                + "button{padding:7px 14px;border:none;border-radius:6px;background:#2563eb;color:#fff;cursor:pointer;font-size:14px}"
                + "button.danger{background:#dc2626}.btn{display:inline-block;padding:7px 14px;border-radius:6px;background:#e5e7eb;color:#111827;text-decoration:none;font-size:14px}"
                + ".tag{display:inline-block;padding:2px 8px;border-radius:999px;background:#e5e7eb;font-size:12px;margin-right:6px}"
                + ".tag.green{background:#d1fae5;color:#065f46}.tag.red{background:#fee2e2;color:#991b1b}.tag.blue{background:#dbeafe;color:#1e40af}"
                + ".alert{background:#fef3c7;color:#92400e;padding:12px 20px;border-radius:8px;margin:16px auto;max-width:1000px}"
                + ".muted{color:#6b7280;font-size:13px}h2{font-size:18px;margin-top:0}"
                + "label{display:block;margin:10px 0 4px;font-size:13px;color:#374151}"
                + "form{margin:0}"
                + "</style></head><body>" + body + "</body></html>";
    }

    private String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /** 未登录。 */
    public static class UnauthorizedException extends RuntimeException {
    }

    /** 无权限。 */
    public static class ForbiddenException extends RuntimeException {
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(UnauthorizedException.class)
    public String onUnauthorized() {
        return "redirect:/login";
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(ForbiddenException.class)
    @org.springframework.web.bind.annotation.ResponseBody
    public String onForbidden() {
        return page("无权限", "<div class='card'><h2>403 无权限</h2>"
                + "<p>当前账号无此操作权限。</p><a href='/' class='btn'>返回首页</a></div>");
    }
}
