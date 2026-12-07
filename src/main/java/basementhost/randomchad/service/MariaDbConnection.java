package basementhost.randomchad.service;

import basementhost.randomchad.model.MariaDbSettings;
import org.mariadb.jdbc.Driver;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;

final class MariaDbConnection {
	private final MariaDbSettings settings;
	private final Driver driver = new Driver();

	MariaDbConnection(MariaDbSettings settings) {
		this.settings = settings;
	}

	Connection open() throws SQLException {
		Properties properties = new Properties();
		properties.setProperty("user", settings.user());
		properties.setProperty("password", settings.password());
		properties.setProperty("sslMode", settings.sslMode());
		properties.setProperty("connectTimeout", "2000");
		properties.setProperty("socketTimeout", "3000");
		return driver.connect(settings.connectionUrl(), properties);
	}

	static <T> T transaction(Connection connection, Operation<T> operation) throws SQLException {
		connection.setAutoCommit(false);
		try {
			T result = operation.run();
			connection.commit();
			return result;
		} catch (SQLException | RuntimeException exception) {
			try {
				connection.rollback();
			} catch (SQLException rollback) {
				exception.addSuppressed(rollback);
			}
			throw exception;
		}
	}

	@FunctionalInterface
	interface Operation<T> {
		T run() throws SQLException;
	}
}
