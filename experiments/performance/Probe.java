import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.TreeMap;
import java.util.concurrent.Executors;

class Probe {

  public static void main(String[] args) throws Exception {
    var sql = Files.readString(Path.of("/shipments.sql"));
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 9090), 0);
    server.setExecutor(Executors.newFixedThreadPool(2));
    server.createContext("/", exchange -> {
      try (
        exchange;
        var db = DriverManager.getConnection(
          "jdbc:postgresql://127.0.0.1/postgres",
          "postgres",
          ""
        );
        var query = db.prepareStatement(sql)
      ) {
        var day = LocalDate.of(2024, 4, 1);
        for (int i = 1; i <= 3; i++) query.setObject(i, day);
        var rows = new TreeMap<String, Long>();
        try (var result = query.executeQuery()) {
          while (result.next())
            rows.put(result.getString(1) + "/" + result.getString(2), result.getLong(3));
        }
        byte[] body = rows.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
      } catch (SQLException error) {
        error.printStackTrace();
      }
    });
    server.start();
  }
}
