import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Учебная информационная система учёта заказов кофейни.
 * Java 17 + SQLite JDBC. Все денежные значения хранятся в копейках.
 */
public class CoffeeApp {
    private static final Scanner IN = new Scanner(System.in);
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Path DB_PATH = Path.of("coffee_orders.db").toAbsolutePath();

    public static void main(String[] args) {
        try (Database db = new Database(DB_PATH)) {
            db.initialize();
            CoffeeService service = new CoffeeService(db);
            System.out.println("Система учёта заказов кофейни");
            System.out.println("База данных: " + DB_PATH);
            mainMenu(service);
        } catch (Exception e) {
            System.err.println("Не удалось запустить приложение: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static void mainMenu(CoffeeService s) {
        while (true) {
            System.out.println("""

                    ===== ГЛАВНОЕ МЕНЮ =====
                    1. Меню товаров
                    2. Клиенты
                    3. Создать заказ
                    4. Журнал заказов
                    5. Отчёт о продажах
                    6. Резервная копия базы
                    0. Выход
                    """);
            switch (readInt("Выберите пункт: ", 0, 6)) {
                case 1 -> productsMenu(s);
                case 2 -> customersMenu(s);
                case 3 -> createOrder(s);
                case 4 -> ordersMenu(s);
                case 5 -> salesMenu(s);
                case 6 -> backup(s);
                case 0 -> { System.out.println("Работа завершена."); return; }
            }
        }
    }

    private static void productsMenu(CoffeeService s) {
        while (true) {
            System.out.println("""

                    --- ТОВАРЫ ---
                    1. Показать меню
                    2. Добавить товар
                    3. Изменить товар
                    4. Включить/отключить доступность
                    0. Назад
                    """);
            int c = readInt("Пункт: ", 0, 4);
            try {
                if (c == 0) return;
                if (c == 1) printProducts(s.getProducts(false));
                if (c == 2) {
                    String name = readText("Название: ");
                    String category = readText("Категория: ");
                    long price = readMoney("Цена, руб.: ");
                    s.addProduct(name, category, price);
                    System.out.println("Товар добавлен.");
                }
                if (c == 3) {
                    int id = readInt("ID товара: ", 1, Integer.MAX_VALUE);
                    String name = readText("Новое название: ");
                    String category = readText("Новая категория: ");
                    long price = readMoney("Новая цена, руб.: ");
                    s.updateProduct(id, name, category, price);
                    System.out.println("Товар изменён.");
                }
                if (c == 4) {
                    int id = readInt("ID товара: ", 1, Integer.MAX_VALUE);
                    s.toggleProduct(id);
                    System.out.println("Доступность изменена.");
                }
            } catch (Exception e) { showError(e); }
        }
    }

    private static void customersMenu(CoffeeService s) {
        while (true) {
            System.out.println("""

                    --- КЛИЕНТЫ ---
                    1. Список клиентов
                    2. Добавить клиента
                    3. Изменить клиента
                    4. Поиск клиента
                    0. Назад
                    """);
            int c = readInt("Пункт: ", 0, 4);
            try {
                if (c == 0) return;
                if (c == 1) printCustomers(s.getCustomers(""));
                if (c == 2) {
                    s.addCustomer(readText("Имя: "), readOptional("Телефон (можно пусто): "));
                    System.out.println("Клиент добавлен.");
                }
                if (c == 3) {
                    int id = readInt("ID клиента: ", 2, Integer.MAX_VALUE);
                    s.updateCustomer(id, readText("Новое имя: "), readOptional("Новый телефон: "));
                    System.out.println("Клиент изменён.");
                }
                if (c == 4) printCustomers(s.getCustomers(readText("Часть имени или телефона: ")));
            } catch (Exception e) { showError(e); }
        }
    }

    private static void createOrder(CoffeeService s) {
        try {
            printCustomers(s.getCustomers(""));
            int customerId = readInt("ID клиента (1 — Гость): ", 1, Integer.MAX_VALUE);
            List<CartItem> cart = new ArrayList<>();
            while (true) {
                printProducts(s.getProducts(true));
                int id = readInt("ID товара (0 — завершить, -1 — удалить позицию, -2 — очистить корзину): ", -2, Integer.MAX_VALUE);
                if (id == 0) break;
                if (id == -2) {
                    cart.clear();
                    System.out.println("Корзина очищена.");
                    continue;
                }
                if (id == -1) {
                    int removeId = readInt("ID товара для удаления: ", 1, Integer.MAX_VALUE);
                    boolean removed = cart.removeIf(item -> item.productId == removeId);
                    System.out.println(removed ? "Позиция удалена." : "Такой позиции нет в корзине.");
                    System.out.println("Текущий итог: " + money(s.cartTotal(cart)));
                    continue;
                }
                int qty = readInt("Количество (1–99): ", 1, 99);
                s.addToCart(cart, id, qty);
                System.out.println("Текущий итог: " + money(s.cartTotal(cart)));
            }
            if (cart.isEmpty()) { System.out.println("Корзина пуста."); return; }
            System.out.println("Итого: " + money(s.cartTotal(cart)));
            String note = readOptional("Комментарий: ");
            long orderId = s.createOrder(customerId, cart, note);
            System.out.println("Заказ №" + orderId + " сохранён.");
        } catch (Exception e) { showError(e); }
    }

    private static void ordersMenu(CoffeeService s) {
        while (true) {
            System.out.println("""

                    --- ЖУРНАЛ ЗАКАЗОВ ---
                    1. Все заказы
                    2. Поиск по номеру, имени или телефону
                    3. Фильтр по статусу
                    4. Просмотр состава заказа
                    5. Перевести заказ на следующий этап
                    6. Оплатить заказ
                    7. Выдать заказ
                    8. Отменить заказ
                    0. Назад
                    """);
            int c = readInt("Пункт: ", 0, 8);
            try {
                if (c == 0) return;
                if (c == 1) printOrders(s.searchOrders("", ""));
                if (c == 2) printOrders(s.searchOrders(readText("Поисковая строка: "), ""));
                if (c == 3) {
                    System.out.println("Статусы: Новый, Готовится, Готов, Выдан, Отменён");
                    printOrders(s.searchOrders("", readText("Статус: ")));
                }
                if (c == 4) s.printOrder(readInt("Номер заказа: ", 1, Integer.MAX_VALUE));
                if (c == 5) {
                    s.advanceOrder(readInt("Номер заказа: ", 1, Integer.MAX_VALUE));
                    System.out.println("Статус изменён.");
                }
                if (c == 6) {
                    int id = readInt("Номер заказа: ", 1, Integer.MAX_VALUE);
                    System.out.println("1. Наличные  2. Карта");
                    int method = readInt("Способ оплаты: ", 1, 2);
                    s.payOrder(id, method == 1 ? "Наличные" : "Карта");
                    System.out.println("Оплата зарегистрирована.");
                }
                if (c == 7) {
                    s.issueOrder(readInt("Номер заказа: ", 1, Integer.MAX_VALUE));
                    System.out.println("Заказ выдан.");
                }
                if (c == 8) {
                    s.cancelOrder(readInt("Номер заказа: ", 1, Integer.MAX_VALUE));
                    System.out.println("Заказ отменён.");
                }
            } catch (Exception e) { showError(e); }
        }
    }

    private static void salesMenu(CoffeeService s) {
        try {
            LocalDate from = LocalDate.parse(readText("Дата начала (ГГГГ-ММ-ДД): "));
            LocalDate to = LocalDate.parse(readText("Дата окончания (ГГГГ-ММ-ДД): "));
            if (to.isBefore(from)) throw new IllegalArgumentException("Дата окончания раньше даты начала.");
            List<String> report = s.salesReport(from, to);
            report.forEach(System.out::println);
            System.out.println("1. Экспорт CSV  2. Экспорт TXT  0. Не экспортировать");
            int c = readInt("Выбор: ", 0, 2);
            if (c == 1) System.out.println("Создан файл: " + s.exportReport(from, to, true));
            if (c == 2) System.out.println("Создан файл: " + s.exportReport(from, to, false));
        } catch (Exception e) { showError(e); }
    }

    private static void backup(CoffeeService s) {
        try {
            String path = readText("Путь к файлу копии (например backup/coffee_copy.db): ");
            s.backup(Path.of(path));
            System.out.println("Резервная копия создана: " + Path.of(path).toAbsolutePath());
        } catch (Exception e) { showError(e); }
    }

    private static void printProducts(List<String[]> rows) {
        System.out.println("\nID | Название | Категория | Цена | Доступен");
        rows.forEach(r -> System.out.printf("%s | %s | %s | %s | %s%n",
                r[0], r[1], r[2], money(Long.parseLong(r[3])), r[4]));
    }
    private static void printCustomers(List<String[]> rows) {
        System.out.println("\nID | Имя | Телефон");
        rows.forEach(r -> System.out.printf("%s | %s | %s%n", r[0], r[1], r[2]));
    }
    private static void printOrders(List<OrderInfo> rows) {
        System.out.println("\n№ | Создан | Клиент | Статус | Оплачен | Сумма");
        rows.forEach(o -> System.out.printf("%d | %s | %s | %s | %s | %s%n",
                o.id, o.created, o.customer, o.status, o.paid ? "Да" : "Нет", money(o.total)));
    }
    private static int readInt(String prompt, int min, int max) {
        while (true) {
            System.out.print(prompt);
            try {
                int v = Integer.parseInt(IN.nextLine().trim());
                if (v >= min && v <= max) return v;
            } catch (Exception ignored) { }
            System.out.println("Введите целое число от " + min + " до " + max + ".");
        }
    }
    private static String readText(String prompt) {
        while (true) {
            System.out.print(prompt);
            String v = IN.nextLine().trim();
            if (!v.isEmpty()) return v;
            System.out.println("Поле не должно быть пустым.");
        }
    }
    private static String readOptional(String prompt) {
        System.out.print(prompt);
        return IN.nextLine().trim();
    }
    private static long readMoney(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                String s = IN.nextLine().trim().replace(',', '.');
                java.math.BigDecimal rub = new java.math.BigDecimal(s);
                long kop = rub.multiply(java.math.BigDecimal.valueOf(100)).longValueExact();
                if (kop > 0) return kop;
            } catch (Exception ignored) { }
            System.out.println("Введите положительную сумму, например 250 или 250.50.");
        }
    }
    private static String money(long kopecks) {
        return String.format(Locale.forLanguageTag("ru-RU"), "%.2f руб.", kopecks / 100.0);
    }
    private static void showError(Exception e) {
        System.out.println("Операция не выполнена: " + e.getMessage());
    }

    static class CartItem {
        final int productId;
        final String name;
        final long priceKopecks;
        int qty;
        CartItem(int productId, String name, long priceKopecks, int qty) {
            this.productId = productId; this.name = name;
            this.priceKopecks = priceKopecks; this.qty = qty;
        }
    }

    static class OrderInfo {
        final int id;
        final String created, customer, status;
        final boolean paid;
        final long total;
        OrderInfo(int id, String created, String customer, String status, boolean paid, long total) {
            this.id=id; this.created=created; this.customer=customer;
            this.status=status; this.paid=paid; this.total=total;
        }
    }

    static class Database implements AutoCloseable {
        private final Connection connection;
        Database(Path path) throws SQLException {
            connection = DriverManager.getConnection("jdbc:sqlite:" + path);
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
                st.execute("PRAGMA busy_timeout = 5000");
            }
        }
        Connection connection() { return connection; }

        void initialize() throws SQLException {
            String[] ddl = {
                "CREATE TABLE IF NOT EXISTS customers (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, phone TEXT NOT NULL DEFAULT '')",
                "CREATE UNIQUE INDEX IF NOT EXISTS ux_customers_phone ON customers(phone) WHERE phone <> ''",
                "CREATE TABLE IF NOT EXISTS products (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, category TEXT NOT NULL," +
                    "price_kopecks INTEGER NOT NULL CHECK(price_kopecks > 0), active INTEGER NOT NULL CHECK(active IN (0,1)))",
                "CREATE TABLE IF NOT EXISTS orders (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL REFERENCES customers(id)," +
                    "created_at TEXT NOT NULL, status TEXT NOT NULL CHECK(status IN ('Новый','Готовится','Готов','Выдан','Отменён'))," +
                    "paid INTEGER NOT NULL DEFAULT 0 CHECK(paid IN (0,1)), payment_method TEXT NOT NULL DEFAULT 'Не оплачено'," +
                    "comment TEXT NOT NULL DEFAULT '', paid_at TEXT NOT NULL DEFAULT '')",
                "CREATE TABLE IF NOT EXISTS order_items (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, order_id INTEGER NOT NULL REFERENCES orders(id)," +
                    "product_id INTEGER NOT NULL REFERENCES products(id), product_name TEXT NOT NULL," +
                    "price_kopecks INTEGER NOT NULL CHECK(price_kopecks > 0), qty INTEGER NOT NULL CHECK(qty BETWEEN 1 AND 99)," +
                    "UNIQUE(order_id, product_id))",
                "CREATE INDEX IF NOT EXISTS ix_orders_created ON orders(created_at)",
                "CREATE INDEX IF NOT EXISTS ix_orders_paid_at ON orders(paid_at)",
                "CREATE INDEX IF NOT EXISTS ix_items_order ON order_items(order_id)"
            };
            try (Statement st = connection.createStatement()) {
                for (String sql : ddl) st.execute(sql);
            }
            seed();
        }

        private void seed() throws SQLException {
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT OR IGNORE INTO customers(id,name,phone) VALUES(1,'Гость','')")) {
                ps.executeUpdate();
            }
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM products")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    String[][] data = {
                        {"Эспрессо","Кофе","15000"}, {"Американо","Кофе","18000"},
                        {"Капучино","Кофе","23000"}, {"Латте","Кофе","25000"},
                        {"Круассан","Выпечка","17000"}
                    };
                    try (PreparedStatement ps = connection.prepareStatement(
                            "INSERT INTO products(name,category,price_kopecks,active) VALUES(?,?,?,1)")) {
                        for (String[] row : data) {
                            ps.setString(1,row[0]); ps.setString(2,row[1]);
                            ps.setLong(3,Long.parseLong(row[2])); ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
            }
        }
        @Override public void close() throws SQLException { connection.close(); }
    }

    static class CoffeeService {
        private final Database db;
        CoffeeService(Database db) { this.db = db; }
        private Connection c() { return db.connection(); }

        List<String[]> getProducts(boolean activeOnly) throws SQLException {
            List<String[]> out = new ArrayList<>();
            String sql = "SELECT id,name,category,price_kopecks,active FROM products " +
                    (activeOnly ? "WHERE active=1 " : "") + "ORDER BY id";
            try (Statement st=c().createStatement(); ResultSet rs=st.executeQuery(sql)) {
                while(rs.next()) out.add(new String[]{rs.getString(1),rs.getString(2),rs.getString(3),
                        rs.getString(4),rs.getInt(5)==1?"Да":"Нет"});
            }
            return out;
        }
        void addProduct(String name,String category,long price) throws SQLException {
            validateText(name,100,"Название"); validateText(category,50,"Категория");
            if(price<=0) throw new IllegalArgumentException("Цена должна быть положительной.");
            try(PreparedStatement ps=c().prepareStatement(
                    "INSERT INTO products(name,category,price_kopecks,active) VALUES(?,?,?,1)")) {
                ps.setString(1,name); ps.setString(2,category); ps.setLong(3,price); ps.executeUpdate();
            }
        }
        void updateProduct(int id,String name,String category,long price) throws SQLException {
            validateText(name,100,"Название"); validateText(category,50,"Категория");
            if(price<=0) throw new IllegalArgumentException("Цена должна быть положительной.");
            try(PreparedStatement ps=c().prepareStatement(
                    "UPDATE products SET name=?,category=?,price_kopecks=? WHERE id=?")) {
                ps.setString(1,name); ps.setString(2,category); ps.setLong(3,price); ps.setInt(4,id);
                if(ps.executeUpdate()==0) throw new IllegalArgumentException("Товар не найден.");
            }
        }
        void toggleProduct(int id) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement(
                    "UPDATE products SET active=1-active WHERE id=?")) {
                ps.setInt(1,id); if(ps.executeUpdate()==0) throw new IllegalArgumentException("Товар не найден.");
            }
        }
        List<String[]> getCustomers(String query) throws SQLException {
            List<String[]> out=new ArrayList<>();
            try(PreparedStatement ps=c().prepareStatement(
                    "SELECT id,name,phone FROM customers WHERE name LIKE ? OR phone LIKE ? ORDER BY id")) {
                ps.setString(1,"%"+query+"%"); ps.setString(2,"%"+query+"%");
                try(ResultSet rs=ps.executeQuery()) {
                    while(rs.next()) out.add(new String[]{rs.getString(1),rs.getString(2),rs.getString(3)});
                }
            }
            return out;
        }
        void addCustomer(String name,String phone) throws SQLException {
            validateText(name,100,"Имя"); validatePhone(phone);
            try(PreparedStatement ps=c().prepareStatement("INSERT INTO customers(name,phone) VALUES(?,?)")) {
                ps.setString(1,name); ps.setString(2,phone); ps.executeUpdate();
            } catch(SQLException e) { if(e.getMessage().contains("UNIQUE")) throw new IllegalArgumentException("Телефон уже зарегистрирован."); throw e; }
        }
        void updateCustomer(int id,String name,String phone) throws SQLException {
            if(id==1) throw new IllegalArgumentException("Служебную запись «Гость» изменять нельзя.");
            validateText(name,100,"Имя"); validatePhone(phone);
            try(PreparedStatement ps=c().prepareStatement("UPDATE customers SET name=?,phone=? WHERE id=?")) {
                ps.setString(1,name); ps.setString(2,phone); ps.setInt(3,id);
                if(ps.executeUpdate()==0) throw new IllegalArgumentException("Клиент не найден.");
            } catch(SQLException e) { if(e.getMessage().contains("UNIQUE")) throw new IllegalArgumentException("Телефон уже зарегистрирован."); throw e; }
        }
        void addToCart(List<CartItem> cart,int productId,int qty) throws SQLException {
            if(qty<1 || qty>99) throw new IllegalArgumentException("Количество должно быть от 1 до 99.");
            try(PreparedStatement ps=c().prepareStatement(
                    "SELECT name,price_kopecks FROM products WHERE id=? AND active=1")) {
                ps.setInt(1,productId);
                try(ResultSet rs=ps.executeQuery()) {
                    if(!rs.next()) throw new IllegalArgumentException("Товар не найден или недоступен.");
                    for(CartItem item:cart) if(item.productId==productId) {
                        if(item.qty+qty>99) throw new IllegalArgumentException("Итоговое количество не может превышать 99.");
                        item.qty+=qty; return;
                    }
                    cart.add(new CartItem(productId,rs.getString(1),rs.getLong(2),qty));
                }
            }
        }
        long cartTotal(List<CartItem> cart) {
            long sum=0; for(CartItem item:cart) sum=Math.addExact(sum,Math.multiplyExact(item.priceKopecks,item.qty));
            return sum;
        }
        long createOrder(int customerId,List<CartItem> cart,String comment) throws SQLException {
            if(cart.isEmpty()) throw new IllegalArgumentException("Нельзя сохранить пустой заказ.");
            if(comment.length()>500) throw new IllegalArgumentException("Комментарий длиннее 500 символов.");
            boolean old=c().getAutoCommit(); c().setAutoCommit(false);
            try {
                try(PreparedStatement check=c().prepareStatement("SELECT 1 FROM customers WHERE id=?")) {
                    check.setInt(1,customerId); try(ResultSet rs=check.executeQuery()) {
                        if(!rs.next()) throw new IllegalArgumentException("Клиент не найден.");
                    }
                }
                long orderId;
                try(PreparedStatement ps=c().prepareStatement(
                        "INSERT INTO orders(customer_id,created_at,status,paid,payment_method,comment,paid_at) VALUES(?,?, 'Новый',0,'Не оплачено',?,'')",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1,customerId); ps.setString(2,LocalDateTime.now().format(DATE_TIME));
                    ps.setString(3,comment); ps.executeUpdate();
                    try(ResultSet keys=ps.getGeneratedKeys()) {
                        if(!keys.next()) throw new SQLException("Не удалось получить номер заказа.");
                        orderId=keys.getLong(1);
                    }
                }
                try(PreparedStatement ps=c().prepareStatement(
                        "INSERT INTO order_items(order_id,product_id,product_name,price_kopecks,qty) VALUES(?,?,?,?,?)")) {
                    for(CartItem item:cart) {
                        ps.setLong(1,orderId); ps.setInt(2,item.productId); ps.setString(3,item.name);
                        ps.setLong(4,item.priceKopecks); ps.setInt(5,item.qty); ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c().commit(); return orderId;
            } catch(Exception e) {
                c().rollback();
                if(e instanceof SQLException se) throw se;
                if(e instanceof RuntimeException re) throw re;
                throw new SQLException(e);
            } finally { c().setAutoCommit(old); }
        }
        List<OrderInfo> searchOrders(String query,String status) throws SQLException {
            List<OrderInfo> out=new ArrayList<>();
            String sql="SELECT o.id,o.created_at,c.name,o.status,o.paid,"+
                    "COALESCE((SELECT SUM(i.price_kopecks*i.qty) FROM order_items i WHERE i.order_id=o.id),0) "+
                    "FROM orders o JOIN customers c ON c.id=o.customer_id "+
                    "WHERE (CAST(o.id AS TEXT) LIKE ? OR c.name LIKE ? OR c.phone LIKE ?) AND (?='' OR o.status=?) ORDER BY o.id DESC";
            try(PreparedStatement ps=c().prepareStatement(sql)) {
                String q="%"+query+"%"; ps.setString(1,q); ps.setString(2,q); ps.setString(3,q);
                ps.setString(4,status); ps.setString(5,status);
                try(ResultSet rs=ps.executeQuery()) {
                    while(rs.next()) out.add(new OrderInfo(rs.getInt(1),rs.getString(2),rs.getString(3),
                            rs.getString(4),rs.getInt(5)==1,rs.getLong(6)));
                }
            }
            return out;
        }
        void printOrder(int id) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement(
                    "SELECT o.id,o.created_at,c.name,o.status,o.paid,o.payment_method,o.comment,o.paid_at,"+
                    "i.product_name,i.price_kopecks,i.qty FROM orders o JOIN customers c ON c.id=o.customer_id "+
                    "JOIN order_items i ON i.order_id=o.id WHERE o.id=? ORDER BY i.id")) {
                ps.setInt(1,id); long total=0; boolean found=false;
                try(ResultSet rs=ps.executeQuery()) {
                    while(rs.next()) {
                        found=true;
                        if(rs.isFirst()) System.out.printf("%nЗаказ №%d | %s | %s | %s | Оплата: %s (%s)%nКомментарий: %s%n",
                                rs.getInt(1),rs.getString(2),rs.getString(3),rs.getString(4),
                                rs.getInt(5)==1?"Да":"Нет",rs.getString(6),rs.getString(7));
                        long line=rs.getLong(10)*rs.getInt(11); total+=line;
                        System.out.printf("  %s — %d x %s = %s%n",rs.getString(9),rs.getInt(11),money(rs.getLong(10)),money(line));
                    }
                }
                if(!found) throw new IllegalArgumentException("Заказ не найден.");
                System.out.println("Итого: "+money(total));
            }
        }
        void advanceOrder(int id) throws SQLException {
            String current=getStatus(id); String next=switch(current) {
                case "Новый" -> "Готовится"; case "Готовится" -> "Готов";
                default -> throw new IllegalArgumentException("Для этого статуса переход недоступен.");
            };
            setStatus(id,next);
        }
        void setStatus(int id,String status) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement("UPDATE orders SET status=? WHERE id=?")) {
                ps.setString(1,status); ps.setInt(2,id); if(ps.executeUpdate()==0) throw new IllegalArgumentException("Заказ не найден.");
            }
        }
        String getStatus(int id) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement("SELECT status FROM orders WHERE id=?")) {
                ps.setInt(1,id); try(ResultSet rs=ps.executeQuery()) {
                    if(!rs.next()) throw new IllegalArgumentException("Заказ не найден."); return rs.getString(1);
                }
            }
        }
        void payOrder(int id,String method) throws SQLException {
            String status=getStatus(id);
            if(status.equals("Отменён") || status.equals("Выдан")) throw new IllegalArgumentException("Этот заказ нельзя оплатить.");
            try(PreparedStatement ps=c().prepareStatement(
                    "UPDATE orders SET paid=1,payment_method=?,paid_at=? WHERE id=? AND paid=0")) {
                ps.setString(1,method); ps.setString(2,LocalDateTime.now().format(DATE_TIME)); ps.setInt(3,id);
                if(ps.executeUpdate()==0) throw new IllegalArgumentException("Заказ уже оплачен.");
            }
        }
        void issueOrder(int id) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement(
                    "UPDATE orders SET status='Выдан' WHERE id=? AND status='Готов' AND paid=1")) {
                ps.setInt(1,id); if(ps.executeUpdate()==0)
                    throw new IllegalArgumentException("Выдача разрешена только для готового и оплаченного заказа.");
            }
        }
        void cancelOrder(int id) throws SQLException {
            try(PreparedStatement ps=c().prepareStatement(
                    "UPDATE orders SET status='Отменён' WHERE id=? AND paid=0 AND status NOT IN ('Выдан','Отменён')")) {
                ps.setInt(1,id); if(ps.executeUpdate()==0)
                    throw new IllegalArgumentException("Отмена запрещена для оплаченного, выданного или отменённого заказа.");
            }
        }
        List<String> salesReport(LocalDate from,LocalDate to) throws SQLException {
            List<String> out=new ArrayList<>(); long total=0;
            String sql="SELECT i.product_name,SUM(i.qty),SUM(i.price_kopecks*i.qty) "+
                    "FROM orders o JOIN order_items i ON i.order_id=o.id "+
                    "WHERE o.paid=1 AND date(o.paid_at) BETWEEN date(?) AND date(?) "+
                    "GROUP BY i.product_name ORDER BY i.product_name";
            out.add("ОТЧЁТ О ПРОДАЖАХ: "+from+" — "+to+" (по дате оплаты)");
            try(PreparedStatement ps=c().prepareStatement(sql)) {
                ps.setString(1,from.toString()); ps.setString(2,to.toString());
                try(ResultSet rs=ps.executeQuery()) {
                    while(rs.next()) {
                        long sum=rs.getLong(3); total+=sum;
                        out.add(rs.getString(1)+" | количество: "+rs.getLong(2)+" | сумма: "+money(sum));
                    }
                }
            }
            out.add("ИТОГО: "+money(total)); return out;
        }
        String exportReport(LocalDate from,LocalDate to,boolean csv) throws SQLException,IOException {
            List<String> lines=salesReport(from,to);
            String filename="sales_"+from+"_to_"+to+(csv?".csv":".txt");
            try(BufferedWriter w=Files.newBufferedWriter(Path.of(filename),StandardCharsets.UTF_8)) {
                if(csv) {
                    w.write("Отчёт;"+from+";"+to); w.newLine();
                    w.write("Показатель;Значение"); w.newLine();
                    for(int i=1;i<lines.size()-1;i++) {
                        String[] p=lines.get(i).split(" \\| ",3);
                        w.write(csv(p[0])+";"+csv(p[1])+";"+csv(p[2])); w.newLine();
                    }
                    w.write("Итого;;"+csv(lines.get(lines.size()-1).replace("ИТОГО: ","")));
                } else for(String line:lines) { w.write(line); w.newLine(); }
            }
            return Path.of(filename).toAbsolutePath().toString();
        }
        private String csv(String s) { return "\""+s.replace("\"","\"\"")+"\""; }
        void backup(Path destination) throws SQLException,IOException {
            Path target=destination.toAbsolutePath().normalize();
            Path working=DB_PATH.toAbsolutePath().normalize();
            if(target.equals(working)) throw new IllegalArgumentException("Нельзя перезаписать рабочую базу.");
            if(target.getParent()!=null) Files.createDirectories(target.getParent());
            if(Files.exists(target)) throw new IllegalArgumentException("Файл копии уже существует. Выберите другое имя.");
            String escaped=target.toString().replace("'","''");
            try(Statement st=c().createStatement()) {
                st.execute("VACUUM INTO '"+escaped+"'");
            }
        }
        private void validatePhone(String phone) {
            if(phone.length()>25 || !phone.matches("[+0-9() \\-]*"))
                throw new IllegalArgumentException("Некорректный формат телефона.");
        }
        private void validateText(String value,int max,String field) {
            if(value==null || value.isBlank() || value.length()>max)
                throw new IllegalArgumentException(field+": длина должна быть от 1 до "+max+" символов.");
        }
    }
}
