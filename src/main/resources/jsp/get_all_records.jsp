<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ page import="java.sql.*, java.util.*" %>
<html>
<head>
<style>
th, td { border: solid #ccc; padding: 4px; }
table { margin-bottom: 10px; border-collapse: collapse; }
.error { color: red; }
</style>
</head>
<body>
<%
Class.forName("com.mysql.jdbc.Driver");
try (Connection conn = DriverManager.getConnection(
        "jdbc:mysql://db:3306/easybuggy?useSSL=false", "admin", "password")) {

    // Database-specific identifier quote character ("`" on MySQL, "\"" on Derby)
    DatabaseMetaData dbmd = conn.getMetaData();
    String quote = dbmd.getIdentifierQuoteString();
    if (quote == null || quote.trim().isEmpty()) { quote = ""; }

    // Get a list of tables via JDBC metadata so it works on both MySQL and Derby
    // (Derby has no "SHOW TABLES" statement).
    List<String[]> tables = new ArrayList<>();
    try (ResultSet rs = dbmd.getTables(conn.getCatalog(), null, "%", new String[]{"TABLE"})) {
        while (rs.next()) {
            tables.add(new String[]{ rs.getString("TABLE_SCHEM"), rs.getString("TABLE_NAME") });
        }
    }
    // Get all data from each table
    for (String[] tbl : tables) {
        String schema = tbl[0];
        String table = tbl[1];
        out.println("<h2>" + table + " table</h2>");

        String qualified = (schema != null && !schema.isEmpty())
                ? quote + schema + quote + "." + quote + table + quote
                : quote + table + quote;
        String sql = "SELECT * FROM " + qualified;
        try (PreparedStatement ps = conn.prepareStatement(sql);
            ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData md = rs.getMetaData();
            int cols = md.getColumnCount();
%>
<table>
    <thead><tr>
    <% for (int i = 1; i <= cols; i++) { %>
        <th><%= md.getColumnLabel(i) %></th>
    <% } %>
    </tr></thead>
    <tbody>
    <% while (rs.next()) { %>
        <tr>
        <% for (int i = 1; i <= cols; i++) { %>
            <td><%= rs.getObject(i) %></td>
        <% } %>
        </tr>
    <% } %>
    </tbody>
</table>
<%
        } catch (Exception e) {
            out.println("<p>Error reading table " + table + ": " + e.getMessage() + "</p>");
        }
    }
} catch (Exception e) {
    out.println("<p class='error'>Error: " + e.getMessage() + "</p>");
}
%>
</body>
</html>