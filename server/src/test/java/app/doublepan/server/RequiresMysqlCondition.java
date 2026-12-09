package app.doublepan.server;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * PhoneApiTest starts a local mysqld. Machines without that binary still need {@code mvn package}
 * to finish, so the class is skipped instead of failing the build.
 */
class RequiresMysqlCondition implements ExecutionCondition {

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
        if (MysqlTestServer.isAvailable()) {
            return ConditionEvaluationResult.enabled("mysqld or Docker is available");
        }
        System.out.println(MysqlTestServer.SKIP_MESSAGE);
        return ConditionEvaluationResult.disabled(MysqlTestServer.SKIP_MESSAGE);
    }
}
