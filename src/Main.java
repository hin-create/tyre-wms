import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Executors;

/**
 * 轮胎仓库管理系统 —— 后端入口。
 *
 * 架构：JDK 内置 com.sun.net.httpserver + H2 嵌入式数据库，不需要 Maven/Spring。
 * 启动：java -cp "lib/*;src" Main 8080   （Windows 分号分隔，Linux/macOS 用冒号）
 * 访问：http://localhost:8080
 */
public class Main {

    private static Path WEB_ROOT;
    private static final Random RND = new Random();

    public static void main(String[] args) throws Exception {
        int port = 8080;
        String envPort = System.getenv("PORT");
        if (envPort != null && !envPort.trim().isEmpty()) {
            port = Integer.parseInt(envPort.trim());
        }
        if (args.length > 0) {
            port = Integer.parseInt(args[0]);
        }

        Path base = Paths.get("").toAbsolutePath();
        WEB_ROOT = base.resolve("web").normalize();
        Path dataDir = base.resolve("data");
        Files.createDirectories(dataDir);

        String url = "jdbc:h2:file:" + dataDir.resolve("tires").toString().replace('\\', '/');
        Db.init(url, "sa", "");
        System.out.println("数据库已就绪: " + url);

        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", Main::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        System.out.println("轮胎仓库管理系统已启动 -> http://localhost:" + port);

        if (args.length > 1 && args[1].equals("--open")) {
            try {
                Runtime.getRuntime().exec(new String[]{"cmd", "/c", "start", "", "http://localhost:" + port});
            } catch (Exception ignored) {
            }
        }
    }

    /* ---------------- 请求分发 ---------------- */

    private static void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        try {
            if (path.startsWith("/api/")) {
                Map<String, String> p = params(ex);
                Object data = route(path, ex.getRequestMethod(), p);
                sendJson(ex, 200, Json.write(Json.obj("code", 200, "msg", "ok", "data", data)));
            } else {
                serveStatic(ex, path);
            }
        } catch (IllegalArgumentException e) {
            sendJson(ex, 200, Json.write(Json.obj("code", 400, "msg", e.getMessage(), "data", null)));
        } catch (Exception e) {
            e.printStackTrace();
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            sendJson(ex, 200, Json.write(Json.obj("code", 500, "msg", msg, "data", null)));
        } finally {
            ex.close();
        }
    }

    private static Object route(String path, String method, Map<String, String> p) throws Exception {
        switch (path) {
            case "/api/dashboard":    return dashboard();
            case "/api/tires":        return listTires(p);
            case "/api/tire/lookup":  return lookupTire(p);
            case "/api/tire/save":    return saveTire(p);
            case "/api/tire/delete":  return deleteTire(p);
            case "/api/stock":        return listStock(p);
            case "/api/inbounds":     return listInbounds(p);
            case "/api/inbound/save": return saveInbound(p);
            case "/api/outbounds":    return listOutbounds(p);
            case "/api/outbound/save": return saveOutbound(p);
            case "/api/logs":         return listLogs(p);
            case "/api/stats/brand":  return brandStats();
            default:
                throw new IllegalArgumentException("未知接口: " + path);
        }
    }

    /* ---------------- 参数解析 ---------------- */

    private static Map<String, String> params(HttpExchange ex) throws IOException {
        Map<String, String> p = new LinkedHashMap<>();
        parseQuery(ex.getRequestURI().getRawQuery(), p);
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            byte[] raw = ex.getRequestBody().readAllBytes();
            String body = new String(raw, StandardCharsets.UTF_8).trim();
            if (body.startsWith("{")) {
                p.putAll(Json.parse(body));
            } else if (body.contains("=")) {
                parseQuery(body, p);
            }
        }
        return p;
    }

    private static void parseQuery(String q, Map<String, String> p) {
        if (q == null || q.isEmpty()) {
            return;
        }
        for (String kv : q.split("&")) {
            int i = kv.indexOf('=');
            try {
                if (i < 0) {
                    p.put(URLDecoder.decode(kv, "UTF-8"), "");
                } else {
                    p.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"),
                          URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static String s(Map<String, String> p, String k) {
        String v = p.get(k);
        return v == null ? "" : v.trim();
    }

    private static int i(Map<String, String> p, String k, int def) {
        try {
            return Integer.parseInt(s(p, k));
        } catch (Exception e) {
            return def;
        }
    }

    /* ---------------- 业务：仪表盘 ---------------- */

    private static Map<String, Object> dashboard() throws SQLException {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("tireCount", one("SELECT COUNT(*) FROM tire"));
        d.put("totalQty", one("SELECT COALESCE(SUM(quantity),0) FROM stock"));
        d.put("totalValue", one("SELECT COALESCE(SUM(s.quantity * t.price),0) FROM stock s JOIN tire t ON t.id = s.tire_id"));
        d.put("lowStock", one("SELECT COUNT(*) FROM stock s JOIN tire t ON t.id = s.tire_id WHERE s.quantity < t.safe_stock"));
        d.put("todayIn", one("SELECT COALESCE(SUM(qty),0) FROM inbound WHERE CAST(created_at AS DATE) = CURRENT_DATE"));
        d.put("todayOut", one("SELECT COALESCE(SUM(qty),0) FROM outbound WHERE CAST(created_at AS DATE) = CURRENT_DATE"));

        // 近 7 天出入库趋势
        Map<String, Integer> inMap = new LinkedHashMap<>();
        Map<String, Integer> outMap = new LinkedHashMap<>();
        for (Map<String, Object> r : Db.query(
                "SELECT CAST(created_at AS DATE) d, SUM(qty) q FROM inbound " +
                "WHERE created_at >= DATEADD('DAY', -6, CURRENT_DATE) GROUP BY CAST(created_at AS DATE)")) {
            inMap.put(String.valueOf(r.get("d")), ((Number) r.get("q")).intValue());
        }
        for (Map<String, Object> r : Db.query(
                "SELECT CAST(created_at AS DATE) d, SUM(qty) q FROM outbound " +
                "WHERE created_at >= DATEADD('DAY', -6, CURRENT_DATE) GROUP BY CAST(created_at AS DATE)")) {
            outMap.put(String.valueOf(r.get("d")), ((Number) r.get("q")).intValue());
        }
        List<Object> series = new ArrayList<>();
        DateTimeFormatter df = DateTimeFormatter.ofPattern("MM-dd");
        for (int k = 6; k >= 0; k--) {
            LocalDate day = LocalDate.now().minusDays(k);
            String key = day.toString();
            series.add(Json.obj("date", day.format(df),
                    "in", inMap.getOrDefault(key, 0),
                    "out", outMap.getOrDefault(key, 0)));
        }
        d.put("series", series);

        // 低库存预警列表
        d.put("lowList", Db.query(
                "SELECT t.id, t.code, t.brand, t.spec, t.safe_stock, COALESCE(s.quantity,0) quantity " +
                "FROM tire t LEFT JOIN stock s ON s.tire_id = t.id " +
                "WHERE COALESCE(s.quantity,0) < t.safe_stock " +
                "ORDER BY COALESCE(s.quantity,0) - t.safe_stock LIMIT 8"));
        return d;
    }

    private static Object one(String sql) throws SQLException {
        List<Map<String, Object>> rows = Db.query(sql);
        if (rows.isEmpty()) {
            return 0;
        }
        return rows.get(0).values().iterator().next();
    }

    /* ---------------- 业务：轮胎档案 ---------------- */

    private static List<Map<String, Object>> listTires(Map<String, String> p) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT t.*, COALESCE(s.quantity,0) quantity FROM tire t " +
                "LEFT JOIN stock s ON s.tire_id = t.id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        String kw = s(p, "keyword");
        if (!kw.isEmpty()) {
            sql.append(" AND (t.code LIKE ? OR t.barcode LIKE ? OR t.brand LIKE ? OR t.spec LIKE ? OR t.model LIKE ?)");
            for (int k = 0; k < 5; k++) {
                args.add("%" + kw + "%");
            }
        }
        sql.append(" ORDER BY t.id DESC");
        return Db.query(sql.toString(), args.toArray());
    }

    /** 扫码后按条码或轮胎编号反查轮胎，供入库页自动带入 */
    private static Object lookupTire(Map<String, String> p) throws SQLException {
        String code = s(p, "code");
        if (code.isEmpty()) {
            throw new IllegalArgumentException("缺少条码内容");
        }
        List<Map<String, Object>> rows = Db.query(
                "SELECT t.*, COALESCE(s.quantity,0) quantity FROM tire t " +
                "LEFT JOIN stock s ON s.tire_id = t.id " +
                "WHERE UPPER(t.barcode) = UPPER(?) OR UPPER(t.code) = UPPER(?) " +
                "ORDER BY CASE WHEN UPPER(t.barcode) = UPPER(?) THEN 0 ELSE 1 END LIMIT 1",
                code, code, code);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("未找到该条码对应的轮胎：" + code);
        }
        return rows.get(0);
    }

    private static Object saveTire(Map<String, String> p) throws SQLException {
        String id = s(p, "id");
        String code = s(p, "code");
        if (code.isEmpty()) {
            throw new IllegalArgumentException("轮胎编号不能为空");
        }
        String barcode = s(p, "barcode");
        if (barcode.isEmpty()) {
            barcode = code;
        }
        List<Map<String, Object>> dup = id.isEmpty()
                ? Db.query("SELECT id FROM tire WHERE barcode = ?", barcode)
                : Db.query("SELECT id FROM tire WHERE barcode = ? AND id <> ?", barcode, Integer.parseInt(id));
        if (!dup.isEmpty()) {
            throw new IllegalArgumentException("条码已被其他轮胎使用：" + barcode);
        }
        String brand = s(p, "brand");
        String spec = s(p, "spec");
        String model = s(p, "model");
        String unit = s(p, "unit").isEmpty() ? "条" : s(p, "unit");
        double price = parseDouble(s(p, "price"), "单价");
        int safe = parseInt(s(p, "safeStock"), "安全库存");
        String location = s(p, "location");
        String remark = s(p, "remark");

        if (id.isEmpty()) {
            Db.update("INSERT INTO tire(code,barcode,brand,spec,model,unit,price,safe_stock,location,remark) " +
                      "VALUES(?,?,?,?,?,?,?,?,?,?)", code, barcode, brand, spec, model, unit, price, safe, location, remark);
            List<Map<String, Object>> row = Db.query("SELECT id FROM tire WHERE code = ?", code);
            int newId = ((Number) row.get(0).get("id")).intValue();
            Db.update("INSERT INTO stock(tire_id, quantity, updated_at) VALUES(?,0,CURRENT_TIMESTAMP)", newId);
            return Json.obj("id", newId);
        } else {
            Db.update("UPDATE tire SET code=?, barcode=?, brand=?, spec=?, model=?, unit=?, price=?, safe_stock=?, " +
                      "location=?, remark=? WHERE id=?", code, barcode, brand, spec, model, unit, price, safe, location, remark, Integer.parseInt(id));
            return Json.obj("id", Integer.parseInt(id));
        }
    }

    private static Object deleteTire(Map<String, String> p) throws SQLException {
        int id = i(p, "id", 0);
        if (id <= 0) {
            throw new IllegalArgumentException("缺少轮胎 id");
        }
        List<Map<String, Object>> st = Db.query("SELECT quantity FROM stock WHERE tire_id = ?", id);
        if (!st.isEmpty() && ((Number) st.get(0).get("quantity")).intValue() > 0) {
            throw new IllegalArgumentException("该轮胎库存不为 0，不能删除");
        }
        Db.update("DELETE FROM stock WHERE tire_id = ?", id);
        Db.update("DELETE FROM tire WHERE id = ?", id);
        return "已删除";
    }

    /* ---------------- 业务：库存 ---------------- */

    private static List<Map<String, Object>> listStock(Map<String, String> p) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT t.id, t.code, t.brand, t.spec, t.model, t.unit, t.price, t.safe_stock, t.location, " +
                "COALESCE(s.quantity,0) quantity, s.updated_at " +
                "FROM tire t LEFT JOIN stock s ON s.tire_id = t.id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        String kw = s(p, "keyword");
        if (!kw.isEmpty()) {
            sql.append(" AND (t.code LIKE ? OR t.brand LIKE ? OR t.spec LIKE ? OR t.model LIKE ?)");
            for (int k = 0; k < 4; k++) {
                args.add("%" + kw + "%");
            }
        }
        String status = s(p, "status");
        if ("low".equals(status)) {
            sql.append(" AND COALESCE(s.quantity,0) < t.safe_stock");
        } else if ("ok".equals(status)) {
            sql.append(" AND COALESCE(s.quantity,0) >= t.safe_stock");
        }
        sql.append(" ORDER BY t.id DESC");
        return Db.query(sql.toString(), args.toArray());
    }

    /* ---------------- 业务：入库 ---------------- */

    private static List<Map<String, Object>> listInbounds(Map<String, String> p) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT i.*, t.code, t.brand, t.spec FROM inbound i " +
                "LEFT JOIN tire t ON t.id = i.tire_id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        String kw = s(p, "keyword");
        if (!kw.isEmpty()) {
            sql.append(" AND (i.order_no LIKE ? OR i.supplier LIKE ? OR t.code LIKE ? OR t.brand LIKE ?)");
            for (int k = 0; k < 4; k++) {
                args.add("%" + kw + "%");
            }
        }
        sql.append(" ORDER BY i.id DESC LIMIT 200");
        return Db.query(sql.toString(), args.toArray());
    }

    private static Object saveInbound(Map<String, String> p) throws SQLException {
        int tireId = i(p, "tireId", 0);
        int qty = parseInt(s(p, "qty"), "入库数量");
        double price = parseDouble(s(p, "price"), "单价");
        if (tireId <= 0) {
            throw new IllegalArgumentException("请选择轮胎");
        }
        if (qty <= 0) {
            throw new IllegalArgumentException("入库数量必须大于 0");
        }
        String supplier = s(p, "supplier");
        String op = s(p, "operator");
        String remark = s(p, "remark");
        String orderNo = orderNo("RK");

        Db.begin();
        try {
            Db.update("INSERT INTO inbound(order_no,tire_id,qty,price,supplier,op_name,remark) VALUES(?,?,?,?,?,?,?)",
                    orderNo, tireId, qty, price, supplier, op, remark);
            int n = Db.update("UPDATE stock SET quantity = quantity + ?, updated_at = CURRENT_TIMESTAMP WHERE tire_id = ?", qty, tireId);
            if (n == 0) {
                Db.update("INSERT INTO stock(tire_id,quantity,updated_at) VALUES(?,?,CURRENT_TIMESTAMP)", tireId, qty);
            }
            int balance = balanceOf(tireId);
            Db.update("INSERT INTO stock_log(tire_id,type,qty,balance,ref_no,op_name,note) VALUES(?,?,?,?,?,?,?)",
                    tireId, "IN", qty, balance, orderNo, op, remark);
            Db.commit();
        } catch (Exception e) {
            Db.rollback();
            throw e;
        }
        return Json.obj("orderNo", orderNo);
    }

    /* ---------------- 业务：出库 ---------------- */

    private static List<Map<String, Object>> listOutbounds(Map<String, String> p) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT o.*, t.code, t.brand, t.spec FROM outbound o " +
                "LEFT JOIN tire t ON t.id = o.tire_id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        String kw = s(p, "keyword");
        if (!kw.isEmpty()) {
            sql.append(" AND (o.order_no LIKE ? OR o.receiver LIKE ? OR t.code LIKE ? OR t.brand LIKE ?)");
            for (int k = 0; k < 4; k++) {
                args.add("%" + kw + "%");
            }
        }
        sql.append(" ORDER BY o.id DESC LIMIT 200");
        return Db.query(sql.toString(), args.toArray());
    }

    private static Object saveOutbound(Map<String, String> p) throws SQLException {
        int tireId = i(p, "tireId", 0);
        int qty = parseInt(s(p, "qty"), "出库数量");
        if (tireId <= 0) {
            throw new IllegalArgumentException("请选择轮胎");
        }
        if (qty <= 0) {
            throw new IllegalArgumentException("出库数量必须大于 0");
        }
        int have = balanceOf(tireId);
        if (have < qty) {
            throw new IllegalArgumentException("库存不足：当前 " + have + " 条，出库 " + qty + " 条");
        }
        String receiver = s(p, "receiver");
        String op = s(p, "operator");
        String remark = s(p, "remark");
        String orderNo = orderNo("CK");

        Db.begin();
        try {
            Db.update("INSERT INTO outbound(order_no,tire_id,qty,receiver,op_name,remark) VALUES(?,?,?,?,?,?)",
                    orderNo, tireId, qty, receiver, op, remark);
            Db.update("UPDATE stock SET quantity = quantity - ?, updated_at = CURRENT_TIMESTAMP WHERE tire_id = ?", qty, tireId);
            int balance = balanceOf(tireId);
            Db.update("INSERT INTO stock_log(tire_id,type,qty,balance,ref_no,op_name,note) VALUES(?,?,?,?,?,?,?)",
                    tireId, "OUT", qty, balance, orderNo, op, remark);
            Db.commit();
        } catch (Exception e) {
            Db.rollback();
            throw e;
        }
        return Json.obj("orderNo", orderNo);
    }

    private static int balanceOf(int tireId) throws SQLException {
        List<Map<String, Object>> r = Db.query("SELECT quantity FROM stock WHERE tire_id = ?", tireId);
        return r.isEmpty() ? 0 : ((Number) r.get(0).get("quantity")).intValue();
    }

    /* ---------------- 业务：出入库流水 ---------------- */

    private static List<Map<String, Object>> listLogs(Map<String, String> p) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT l.*, t.code, t.brand, t.spec FROM stock_log l " +
                "LEFT JOIN tire t ON t.id = l.tire_id WHERE 1=1");
        List<Object> args = new ArrayList<>();
        String type = s(p, "type");
        if ("IN".equals(type) || "OUT".equals(type)) {
            sql.append(" AND l.type = ?");
            args.add(type);
        }
        String kw = s(p, "keyword");
        if (!kw.isEmpty()) {
            sql.append(" AND (l.ref_no LIKE ? OR l.op_name LIKE ? OR t.code LIKE ? OR t.brand LIKE ?)");
            for (int k = 0; k < 4; k++) {
                args.add("%" + kw + "%");
            }
        }
        sql.append(" ORDER BY l.id DESC LIMIT 300");
        return Db.query(sql.toString(), args.toArray());
    }

    /* ---------------- 业务：品牌统计 ---------------- */

    private static List<Map<String, Object>> brandStats() throws SQLException {
        return Db.query("SELECT t.brand, COALESCE(SUM(s.quantity),0) qty, " +
                "COALESCE(SUM(s.quantity * t.price),0) amount " +
                "FROM tire t LEFT JOIN stock s ON s.tire_id = t.id " +
                "GROUP BY t.brand ORDER BY qty DESC");
    }

    /* ---------------- 工具 ---------------- */

    private static String orderNo(String prefix) {
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMddHHmmss"));
        return prefix + ts + String.format("%02d", RND.nextInt(100));
    }

    private static int parseInt(String v, String name) {
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException(name + "必须是整数");
        }
    }

    private static double parseDouble(String v, String name) {
        try {
            return Double.parseDouble(v.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException(name + "必须是数字");
        }
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    /* ---------------- 静态文件 ---------------- */

    private static void serveStatic(HttpExchange ex, String path) throws IOException {
        if (path.equals("/") || path.isEmpty()) {
            path = "/index.html";
        }
        Path file = WEB_ROOT.resolve(path.substring(1)).normalize();
        if (!file.startsWith(WEB_ROOT) || !Files.isRegularFile(file)) {
            byte[] notFound = "404 Not Found".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, notFound.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(notFound);
            }
            return;
        }
        String ctype = contentType(file.toString());
        byte[] data = Files.readAllBytes(file);
        ex.getResponseHeaders().set("Content-Type", ctype);
        ex.sendResponseHeaders(200, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }

    private static String contentType(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html")) return "text/html; charset=utf-8";
        if (n.endsWith(".css"))  return "text/css; charset=utf-8";
        if (n.endsWith(".js"))   return "application/javascript; charset=utf-8";
        if (n.endsWith(".json")) return "application/json; charset=utf-8";
        if (n.endsWith(".png"))  return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".svg"))  return "image/svg+xml";
        if (n.endsWith(".ico"))  return "image/x-icon";
        return "application/octet-stream";
    }
}
