package fun.bujj.docaicompareserver.config;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class SaTokenLoginIdProvider implements LoginIdProvider {

    @Override
    public Optional<String> currentLoginId() {
        try {
            if (!StpUtil.isLogin()) {
                return Optional.empty();
            }
            Object id = StpUtil.getLoginId();
            if (id == null) {
                return Optional.empty();
            }
            String s = id.toString().trim();
            return s.isEmpty() ? Optional.empty() : Optional.of(s);
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
