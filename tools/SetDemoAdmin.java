import com.insulator.security.PasswordUtil;
import java.io.Console;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;

/** One-time activation of the locked admin inserted by the public demo seed. */
public class SetDemoAdmin {
    public static void main(String[] args) {
        try {
            activate();
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } catch (SQLException e) {
            System.err.println("Oracle 操作失败，错误码 " + e.getErrorCode() + "。请核对项目库连接和建库步骤。");
            System.exit(1);
        }
    }

    private static void activate() throws SQLException {
        Console console = System.console();
        if (console == null) throw new IllegalStateException("请从交互式终端运行此工具。");
        String url = required("DB_URL"), user = required("DB_USERNAME"), dbPassword = required("DB_PASSWORD");
        char[] password = console.readPassword("admin 新密码（至少 8 位）：");
        char[] confirm = null;
        String hash;
        try {
            if (password == null || Character.codePointCount(password, 0, password.length) < 8)
                throw new IllegalStateException("密码至少需要 8 位。");
            confirm = console.readPassword("请再次输入：");
            if (!Arrays.equals(password, confirm)) throw new IllegalStateException("两次输入不一致。");
            hash = PasswordUtil.hash(new String(password));
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (confirm != null) Arrays.fill(confirm, '\0');
        }

        String update = """
                UPDATE app_user SET password_hash=?, status='ACTIVE'
                WHERE username='admin' AND role_code='ADMIN' AND status='LOCKED'
                  AND password_hash='PENDING_LOCAL_SETUP'
                """;
        try (Connection connection = DriverManager.getConnection(url, user, dbPassword)) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(update)) {
                statement.setString(1, hash);
                if (statement.executeUpdate() != 1)
                    throw new IllegalStateException("未找到唯一待启用的种子管理员。请确认已运行 04，或用已有账号登录。");
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
        console.printf("演示管理员已启用，可用刚设置的密码登录。%n");
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isEmpty()) throw new IllegalStateException("请先设置环境变量 " + name + "。");
        return value;
    }
}
