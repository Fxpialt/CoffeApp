import javafx.application.Application;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import java.io.File;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Графический интерфейс системы учёта заказов кофейни. */
public class CoffeeAppGUI extends Application {
    private CoffeeApp.Database db;
    private CoffeeApp.CoffeeService service;
    private Stage stage;
    private final ObservableList<ProductRow> products = FXCollections.observableArrayList();
    private final ObservableList<CustomerRow> customers = FXCollections.observableArrayList();
    private final ObservableList<OrderRow> orders = FXCollections.observableArrayList();
    private final ObservableList<CartRow> cartRows = FXCollections.observableArrayList();
    private final List<CoffeeApp.CartItem> cart = new ArrayList<>();
    private TableView<ProductRow> productTable;
    private TableView<CustomerRow> customerTable;
    private TableView<OrderRow> orderTable;
    private TableView<CartRow> cartTable;
    private ComboBox<CustomerRow> orderCustomer;
    private Label totalLabel;
    private TextArea reportArea;
    private TextField orderComment;

    public static void main(String[] args) { launch(args); }

    @Override public void start(Stage primaryStage) throws Exception {
        stage = primaryStage;
        Path dataDir = Path.of(System.getProperty("user.home"), "CoffeeApp", "data");
        java.nio.file.Files.createDirectories(dataDir);
        db = new CoffeeApp.Database(dataDir.resolve("coffee_orders.db"));
        db.initialize(); service = new CoffeeApp.CoffeeService(db);
        stage.setTitle("CoffeeApp — система учёта заказов кофейни");
        TabPane tabs = new TabPane();
        tabs.getTabs().addAll(tab("Товары", productsView()), tab("Клиенты", customersView()),
                tab("Новый заказ", orderView()), tab("Журнал заказов", ordersView()), tab("Отчёты и резервная копия", reportsView()));
        BorderPane root = new BorderPane(tabs);
        Label header = new Label("  ☕  CoffeeApp     |     Управление кофейней"); header.getStyleClass().add("header");
        root.setTop(header); root.setPadding(new Insets(14));
        Scene scene = new Scene(root, 1120, 740);
        scene.getStylesheets().add(getClass().getResource("/coffee.css").toExternalForm());
        stage.setMinWidth(900); stage.setMinHeight(620); stage.setScene(scene); stage.show();
        refreshAll();
    }

    private Tab tab(String name, javafx.scene.Node node) { Tab t = new Tab(name, node); t.setClosable(false); return t; }
    private VBox page(String title, javafx.scene.Node content) {
        Label h = new Label(title); h.getStyleClass().add("page-title");
        VBox box = new VBox(14, h, content); box.setPadding(new Insets(18)); VBox.setVgrow(content, Priority.ALWAYS); return box;
    }
    private <T> TableColumn<T,String> col(String title, double width, java.util.function.Function<T,String> value) {
        TableColumn<T,String> c = new TableColumn<>(title); c.setPrefWidth(width); c.setCellValueFactory(d -> new javafx.beans.property.SimpleStringProperty(value.apply(d.getValue()))); return c;
    }
    private VBox productsView() {
        productTable = new TableView<>(products); productTable.getColumns().addAll(
                col("ID",60,r->r.id), col("Наименование",260,r->r.name), col("Категория",180,r->r.category), col("Цена, ₽",120,r->r.price), col("Доступен",100,r->r.active));
        Button add=button("Добавить товар",()->productDialog(null)); Button edit=button("Изменить",()->{ProductRow r=productTable.getSelectionModel().getSelectedItem(); if(r!=null) productDialog(r); else info("Выберите товар.");});
        Button toggle=button("Вкл./выкл. доступность",()->run(()->{ProductRow r=selected(productTable); if(r!=null){service.toggleProduct(Integer.parseInt(r.id)); refreshProducts();}}));
        HBox actions=new HBox(10,add,edit,toggle); return page("Ассортимент кофейни",new VBox(12,productTable,actions));
    }
    private void productDialog(ProductRow row) {
        Dialog<ButtonType> d=dialog(row==null?"Новый товар":"Изменение товара"); TextField name=new TextField(row==null?"":row.name), category=new TextField(row==null?"Кофе":row.category), price=new TextField(row==null?"150":row.price.replace(',','.'));
        GridPane g=form(); g.addRow(0,new Label("Название"),name); g.addRow(1,new Label("Категория"),category); g.addRow(2,new Label("Цена, ₽"),price); d.getDialogPane().setContent(g);
        if(d.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK) run(()->{long p=Math.round(Double.parseDouble(price.getText().replace(',','.'))*100); if(row==null)service.addProduct(name.getText().trim(),category.getText().trim(),p); else service.updateProduct(Integer.parseInt(row.id),name.getText().trim(),category.getText().trim(),p); refreshProducts();});
    }
    private VBox customersView() {
        customerTable=new TableView<>(customers); customerTable.getColumns().addAll(col("ID",70,r->r.id),col("ФИО",300,r->r.name),col("Телефон",220,r->r.phone));
        TextField search=new TextField(); search.setPromptText("Поиск по имени или телефону"); search.textProperty().addListener((o,a,b)->run(()->loadCustomers(b)));
        Button add=button("Добавить клиента",()->customerDialog(null)); Button edit=button("Изменить",()->{CustomerRow r=selected(customerTable);if(r!=null)customerDialog(r);});
        return page("Клиенты кофейни",new VBox(12,search,customerTable,new HBox(10,add,edit)));
    }
    private void customerDialog(CustomerRow row) {
        Dialog<ButtonType>d=dialog(row==null?"Новый клиент":"Изменение клиента"); TextField name=new TextField(row==null?"":row.name),phone=new TextField(row==null?"":row.phone);
        GridPane g=form();g.addRow(0,new Label("Имя"),name);g.addRow(1,new Label("Телефон"),phone);d.getDialogPane().setContent(g);
        if(d.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)run(()->{if(row==null)service.addCustomer(name.getText().trim(),phone.getText().trim());else service.updateCustomer(Integer.parseInt(row.id),name.getText().trim(),phone.getText().trim());loadCustomers("");refreshOrderCustomers();});
    }
    private VBox orderView() {
        productTableForOrder = new TableView<>(products); productTableForOrder.getColumns().addAll(col("Товар",250,r->r.name),col("Категория",150,r->r.category),col("Цена, ₽",100,r->r.price));
        Spinner<Integer> qty=new Spinner<>(1,99,1); qty.setEditable(true); Button add=button("Добавить выбранный товар",()->run(()->{ProductRow r=selected(productTableForOrder);if(r!=null){service.addToCart(cart,Integer.parseInt(r.id),qty.getValue());refreshCart();}}));
        HBox picker=new HBox(10,new Label("Количество:"),qty,add);
        cartTable=new TableView<>(cartRows);cartTable.getColumns().addAll(col("Товар",260,r->r.name),col("Цена, ₽",120,r->r.price),col("Кол-во",100,r->r.qty),col("Сумма, ₽",140,r->r.sum));
        orderCustomer=new ComboBox<>();orderCustomer.setPrefWidth(300); Button remove=button("Убрать из корзины",()->{CartRow r=selected(cartTable);if(r!=null){cart.removeIf(i->i.productId==r.id);refreshCart();}});
        totalLabel=new Label("Итого: 0,00 ₽");totalLabel.getStyleClass().add("total"); Button checkout=button("Оформить заказ",()->checkout());
        orderComment=new TextField();orderComment.setPromptText("Комментарий к заказу (необязательно)");
        VBox content=new VBox(12,new Label("1. Выберите товар"),productTableForOrder,picker,new Separator(),new Label("2. Корзина заказа"),cartTable,remove,new HBox(15,new Label("Клиент:"),orderCustomer),orderComment,new HBox(20,totalLabel,checkout));
        VBox.setVgrow(productTableForOrder,Priority.ALWAYS);VBox.setVgrow(cartTable,Priority.ALWAYS);return page("Оформление нового заказа",content);
    }
    private TableView<ProductRow> productTableForOrder;
    private void checkout(){if(cart.isEmpty()){info("Корзина пуста.");return;}CustomerRow c=orderCustomer.getValue();if(c==null){info("Выберите клиента.");return;}String comment=orderComment.getText();run(()->{long id=service.createOrder(Integer.parseInt(c.id),cart,comment);cart.clear();orderComment.clear();refreshCart();refreshOrders();info("Заказ №"+id+" успешно создан.");});}
    private VBox ordersView() {
        orderTable=new TableView<>(orders);orderTable.getColumns().addAll(col("№",60,r->r.id),col("Дата",170,r->r.created),col("Клиент",190,r->r.customer),col("Статус",120,r->r.status),col("Оплата",100,r->r.paid),col("Сумма, ₽",120,r->r.total));
        TextField query=new TextField();query.setPromptText("Поиск по номеру, имени или телефону");ComboBox<String> status=new ComboBox<>(FXCollections.observableArrayList("Все","Новый","Готовится","Готов","Выдан","Отменён"));status.setValue("Все");
        Button search=button("Найти",()->loadOrders(query.getText(),status.getValue()));Button advance=button("Следующий этап",()->orderAction(0));Button pay=button("Оплатить картой",()->orderAction(1));Button issue=button("Выдать",()->orderAction(2));Button cancel=button("Отменить",()->orderAction(3));Button details=button("Состав заказа",()->orderDetails());
        return page("Журнал заказов и управление статусами",new VBox(12,new HBox(10,query,status,search),orderTable,new HBox(8,details,advance,pay,issue,cancel)));
    }
    private void orderAction(int action){OrderRow r=selected(orderTable);if(r==null)return;run(()->{int id=Integer.parseInt(r.id);switch(action){case 0->service.advanceOrder(id);case 1->service.payOrder(id,"Карта");case 2->service.issueOrder(id);case 3->service.cancelOrder(id);}refreshOrders();});}
    private void orderDetails(){OrderRow r=selected(orderTable);if(r==null)return;run(()->{java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();java.io.PrintStream old=System.out;try{System.setOut(new java.io.PrintStream(b,true,java.nio.charset.StandardCharsets.UTF_8));service.printOrder(Integer.parseInt(r.id));}finally{System.setOut(old);}TextArea t=new TextArea(b.toString(java.nio.charset.StandardCharsets.UTF_8));t.setEditable(false);Alert a=new Alert(Alert.AlertType.INFORMATION);a.setTitle("Состав заказа");a.setHeaderText("Заказ №"+r.id);a.getDialogPane().setContent(t);a.showAndWait();});}
    private VBox reportsView(){DatePicker from=new DatePicker(LocalDate.now().withDayOfMonth(1)),to=new DatePicker(LocalDate.now());reportArea=new TextArea();reportArea.setEditable(false);Button show=button("Сформировать отчёт",()->run(()->reportArea.setText(String.join("\n",service.salesReport(from.getValue(),to.getValue())))));Button csv=button("Экспорт CSV",()->export(from.getValue(),to.getValue(),true));Button txt=button("Экспорт TXT",()->export(from.getValue(),to.getValue(),false));Button backup=button("Резервная копия БД",()->backup());return page("Отчётность и резервное копирование",new VBox(12,new HBox(10,new Label("С:"),from,new Label("По:"),to,show),reportArea,new HBox(10,csv,txt,backup)));}
    private void export(LocalDate f,LocalDate t,boolean csv){run(()->info("Отчёт сохранён: "+service.exportReport(f,t,csv)));}
    private void backup(){FileChooser fc=new FileChooser();fc.setTitle("Сохранить резервную копию");fc.setInitialFileName("coffee_backup.db");File f=fc.showSaveDialog(stage);if(f!=null)run(()->{service.backup(f.toPath());info("Резервная копия создана:\n"+f);});}
    private void refreshAll(){refreshProducts();loadCustomers("");refreshOrderCustomers();refreshCart();refreshOrders();}
    private void refreshProducts(){run(()->{products.clear();for(String[]r:service.getProducts(false))products.add(new ProductRow(r));});}
    private void loadCustomers(String q){try{customers.clear();for(String[]r:service.getCustomers(q))customers.add(new CustomerRow(r));}catch(Exception e){error(e);}}
    private void refreshOrderCustomers(){if(orderCustomer!=null){ObservableList<CustomerRow> list=FXCollections.observableArrayList();try{for(String[]r:service.getCustomers(""))list.add(new CustomerRow(r));}catch(Exception e){error(e);}orderCustomer.setItems(list);if(!list.isEmpty())orderCustomer.getSelectionModel().selectFirst();}}
    private void refreshCart(){cartRows.clear();for(CoffeeApp.CartItem i:cart)cartRows.add(new CartRow(i));if(totalLabel!=null)totalLabel.setText("Итого: "+money(service.cartTotal(cart)));}
    private void refreshOrders(){loadOrders("","Все");}
    private void loadOrders(String q,String s){try{orders.clear();for(CoffeeApp.OrderInfo r:service.searchOrders(q,s.equals("Все")?"":s))orders.add(new OrderRow(r));}catch(Exception e){error(e);}}
    private <T>T selected(TableView<T> table){T r=table.getSelectionModel().getSelectedItem();if(r==null)info("Сначала выберите запись в таблице.");return r;}
    private void run(Checked action){try{action.run();}catch(Exception e){error(e);}}
    private void error(Exception e){new Alert(Alert.AlertType.ERROR,"Операция не выполнена: "+e.getMessage(),ButtonType.OK).showAndWait();}
    private void info(String s){new Alert(Alert.AlertType.INFORMATION,s,ButtonType.OK).showAndWait();}
    private Button button(String text,Runnable action){Button b=new Button(text);b.getStyleClass().add("action");b.setOnAction(e->action.run());return b;}
    private Dialog<ButtonType> dialog(String title){Dialog<ButtonType>d=new Dialog<>();d.setTitle(title);d.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);return d;}
    private GridPane form(){GridPane g=new GridPane();g.setHgap(12);g.setVgap(12);g.setPadding(new Insets(15));return g;}
    private String money(long k){return String.format(java.util.Locale.forLanguageTag("ru-RU"),"%,.2f",k/100.0);}
    @Override public void stop() throws Exception {if(db!=null)db.close();}
    @FunctionalInterface private interface Checked{void run()throws Exception;}
    private record ProductRow(String id,String name,String category,String price,String active){ProductRow(String[]r){this(r[0],r[1],r[2],moneyStatic(Long.parseLong(r[3])),r[4]);}}
    private record CustomerRow(String id,String name,String phone){CustomerRow(String[]r){this(r[0],r[1],r[2]);}public String toString(){return name+(phone.isBlank()?"":" · "+phone);}}
    private record OrderRow(String id,String created,String customer,String status,String paid,String total){OrderRow(CoffeeApp.OrderInfo r){this(""+r.id,r.created,r.customer,r.status,r.paid?"Да":"Нет",moneyStatic(r.total));}}
    private record CartRow(int id,String name,String price,String qty,String sum){CartRow(CoffeeApp.CartItem i){this(i.productId,i.name,moneyStatic(i.priceKopecks),""+i.qty,moneyStatic(i.priceKopecks*i.qty));}}
    private static String moneyStatic(long k){return String.format(java.util.Locale.forLanguageTag("ru-RU"),"%,.2f",k/100.0);}
}
