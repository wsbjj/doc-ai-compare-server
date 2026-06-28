package fun.bujj.docaicompareserver.controller;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.config.CasProperties;
import fun.bujj.docaicompareserver.config.CasAuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ResponseCookie;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.net.URLEncoder;
import java.util.List;
import java.nio.charset.StandardCharsets;

/**
 * CAS 回调与票据校验：
 * - /sso/login：CAS 登录成功后回调此地址，校验 ticket 并在本系统中完成 Sa-Token 登录
 */
@Slf4j
@RestController
@RequestMapping("/api/sso")
@RequiredArgsConstructor
public class SsoController {

    private final CasProperties casProperties;
    private final CasAuthProperties casAuthProperties;

    @Value("${app.frontend-url:/}")
    private String frontendUrl;

    private final RestClient restClient = RestClient.create();

    @GetMapping("/login")
    public ResponseEntity<Void> casLogin(@RequestParam(required = false) String ticket) {
        if (casProperties.isSkipEnabled()) {
            String loginId = casProperties.getEffectiveSkipLoginId();
            StpUtil.login(loginId);
            return redirectHome(
                    casProperties.getEffectiveSkipRealName(),
                    loginId,
                    casProperties.getSkipAvatar(),
                    casProperties.getSkipIdentityTypeId(),
                    casProperties.getSkipIdentityTypeCode(),
                    casProperties.getSkipIdentityTypeName()
            );
        }

        if (ticket == null || ticket.isBlank()) {
            log.warn("CAS 回调缺少 ticket 参数");
            // 没有 ticket 时，直接跳回 /auth/me 让前端重新走登录流程
            return ResponseEntity.status(302)
                    .header("Location", "/")
                    .build();
        }

        try {
            // 调用 CAS /serviceValidate 校验票据
            String service = casProperties.getServiceUrl();
            String validateUrl = UriComponentsBuilder
                    .fromHttpUrl(casProperties.getServerUrl())
                    .path(casProperties.getServiceValidatePath())
                    .queryParam("service", service)
                    .queryParam("ticket", ticket)
                    .build(true)
                    .toUriString();

            log.info("调用 CAS 校验接口, validateUrl={}", validateUrl);

            String xml = restClient.get()
                    .uri(validateUrl)
                    .retrieve()
                    .body(String.class);

            if (xml == null || xml.isBlank()) {
                log.warn("CAS 校验返回空响应");
                return redirectHome();
            }

            // 解析 XML，判断是否 authenticationSuccess
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(new java.io.ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

            NodeList successList = doc.getElementsByTagNameNS("*", "authenticationSuccess");
            if (successList != null && successList.getLength() > 0) {
                Node successNode = successList.item(0);
                // 读取 <cas:user>
                String username = getChildTextContent(successNode, "user");
                if (username == null || username.isBlank()) {
                    log.warn("CAS 校验成功但 user 为空");
                    return redirectHome();
                }

                // 解析 attributes: name(真实姓名) / studentNo(学号)
                Node attributesNode = findChildNode(successNode, "attributes");
                String realName = attributesNode == null ? null : getChildTextContent(attributesNode, "name");
                String studentNo = attributesNode == null ? null : getChildTextContent(attributesNode, "studentNo");

                // 身份类型（截图示例：identityTypeId=1 / identityTypeCode=admin / identityTypeName=管理）
                String identityTypeId = attributesNode == null ? null : getChildTextContent(attributesNode, "identityTypeId");
                String identityTypeCode = attributesNode == null ? null : getChildTextContent(attributesNode, "identityTypeCode");
                String identityTypeName = attributesNode == null ? null : getChildTextContent(attributesNode, "identityTypeName");

                // 头像：CAS 可能通过自定义 attribute 返回（常见字段名：avatar/photo/headImg/userAvatar）
                String avatar = attributesNode == null
                        ? null
                        : firstNonBlank(
                        getChildTextContent(attributesNode, "avatar"),
                        getChildTextContent(attributesNode, "photo"),
                        getChildTextContent(attributesNode, "headImg"),
                        getChildTextContent(attributesNode, "userAvatar"),
                        getChildTextContent(attributesNode, "photoUrl"),
                        getChildTextContent(attributesNode, "headImgUrl")
                );

                // 兜底：有的 CAS 可能没有 studentNo 字段，但 cas:user 就是学号（你当前场景就是这样）
                if (studentNo == null || studentNo.isBlank()) {
                    studentNo = username;
                }

                // 兜底：有的 CAS 可能字段名不一致，此处尝试 userName
                if (realName == null || realName.isBlank()) {
                    realName = attributesNode == null ? null : getChildTextContent(attributesNode, "userName");
                }

                // 权限拦截：允许登录身份列表 + 白名单
                boolean allowed = isAllowedLogin(username, studentNo, identityTypeCode, identityTypeId);
                if (!allowed) {
                    log.warn("非允许身份禁止登录, identityTypeCode={}, identityTypeId={}, identityTypeName={}",
                            identityTypeCode, identityTypeId, identityTypeName);
                    if (StpUtil.isLogin()) {
                        StpUtil.logout();
                    }
                    return redirectNoPermission(realName, studentNo, avatar, identityTypeId, identityTypeCode, identityTypeName);
                }

                StpUtil.login(studentNo);

                log.info("CAS 登录成功，username={}, identityTypeCode={}, identityTypeId={}, identityTypeName={}",
                        username, identityTypeCode, identityTypeId, identityTypeName);
                return redirectHome(realName, studentNo, avatar, identityTypeId, identityTypeCode, identityTypeName);
            } else {
                // 失败分支，打印错误内容
                NodeList failList = doc.getElementsByTagNameNS("*", "authenticationFailure");
                if (failList != null && failList.getLength() > 0) {
                    Node failNode = failList.item(0);
                    String code = failNode.getAttributes() != null
                            && failNode.getAttributes().getNamedItem("code") != null
                            ? failNode.getAttributes().getNamedItem("code").getNodeValue()
                            : "";
                    String msg = failNode.getTextContent();
                    log.warn("CAS 票据校验失败, code={}, msg={}", code, msg);
                } else {
                    log.warn("CAS 票据校验失败，未找到 authenticationSuccess 或 authenticationFailure 节点");
                }
                return redirectHome();
            }
        } catch (Exception e) {
            log.error("CAS ticket 校验异常", e);
            return redirectHome();
        }
    }

    private ResponseEntity<Void> redirectHome(String realName, String studentNo, String avatar,
                                               String identityTypeId, String identityTypeCode, String identityTypeName) {
        ResponseCookie realNameCookie = ResponseCookie.from("cas_realName", encodeCookieValue(realName))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie studentNoCookie = ResponseCookie.from("cas_studentNo", encodeCookieValue(studentNo))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie avatarCookie = ResponseCookie.from("cas_avatar", encodeCookieValue(avatar))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeIdCookie = ResponseCookie.from("cas_identityTypeId", encodeCookieValue(identityTypeId))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeCodeCookie = ResponseCookie.from("cas_identityTypeCode", encodeCookieValue(identityTypeCode))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeNameCookie = ResponseCookie.from("cas_identityTypeName", encodeCookieValue(identityTypeName))
                .httpOnly(true)
                .path("/")
                .build();

        HttpHeaders headers = new HttpHeaders();
        headers.add("Location", frontendUrl);
        headers.add(HttpHeaders.SET_COOKIE, realNameCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, studentNoCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, avatarCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeIdCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeCodeCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeNameCookie.toString());
        return ResponseEntity.status(302).headers(headers).build();
    }

    private ResponseEntity<Void> redirectHome(String realName, String studentNo) {
        return redirectHome(realName, studentNo, null, null, null, null);
    }

    private ResponseEntity<Void> redirectHome() {
        return ResponseEntity.status(302)
                .header("Location", frontendUrl)
                .build();
    }

    private boolean isAllowedLogin(String casUser, String studentNo, String identityTypeCode, String identityTypeId) {
        // 1) 白名单优先：允许 cas:user / studentNo 中任意命中
        if (casAuthProperties.getWhitelistLoginIds() != null && !casAuthProperties.getWhitelistLoginIds().isEmpty()) {
            for (String whitelist : casAuthProperties.getWhitelistLoginIds()) {
                if (whitelist == null || whitelist.isBlank()) continue;
                if (eqIgnoreCase(whitelist, casUser) || eqIgnoreCase(whitelist, studentNo)) {
                    return true;
                }
            }
        }

        // 2) identityTypeCode / identityTypeId 只能二选一配置
        List<String> allowedCodes = casAuthProperties.getAllowedIdentityTypeCodes();
        List<String> allowedIds = casAuthProperties.getAllowedIdentityTypeIds();

        boolean codeSpecified = hasAnyNonBlank(allowedCodes);
        boolean idSpecified = hasAnyNonBlank(allowedIds);

        // 若两者都配置了，按 identityTypeCode 优先（同时在日志里提醒）
        if (codeSpecified && idSpecified) {
            log.warn("cas.auth 允许身份配置同时设置了 allowed-identity-type-codes 和 allowed-identity-type-ids，将优先使用 identityTypeCode");
        }

        if (codeSpecified) {
            if (listContainsAll(allowedCodes)) return true;
            return matchAnyIgnoreCase(allowedCodes, identityTypeCode);
        }

        if (idSpecified) {
            if (listContainsAll(allowedIds)) return true;
            return matchAnyIgnoreCase(allowedIds, identityTypeId);
        }

        // 未配置允许列表：只靠白名单放行，否则拒绝
        return false;
    }

    private boolean hasAnyNonBlank(List<String> list) {
        if (list == null || list.isEmpty()) return false;
        for (String s : list) {
            if (s != null && !s.trim().isEmpty()) return true;
        }
        return false;
    }

    private boolean listContainsAll(List<String> list) {
        if (list == null) return false;
        for (String s : list) {
            if (s != null && s.trim().equalsIgnoreCase("all")) {
                return true;
            }
        }
        return false;
    }

    private boolean matchAnyIgnoreCase(List<String> list, String target) {
        if (list == null || target == null) return false;
        for (String s : list) {
            if (s == null || s.isBlank()) continue;
            if (eqIgnoreCase(s, target)) return true;
        }
        return false;
    }

    private boolean eqIgnoreCase(String a, String b) {
        if (a == null || b == null) return false;
        return a.trim().equalsIgnoreCase(b.trim());
    }

    private ResponseEntity<Void> redirectNoPermission(String realName, String studentNo, String avatar,
                                                        String identityTypeId, String identityTypeCode, String identityTypeName) {
        ResponseCookie realNameCookie = ResponseCookie.from("cas_realName", encodeCookieValue(realName))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie studentNoCookie = ResponseCookie.from("cas_studentNo", encodeCookieValue(studentNo))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie avatarCookie = ResponseCookie.from("cas_avatar", encodeCookieValue(avatar))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeIdCookie = ResponseCookie.from("cas_identityTypeId", encodeCookieValue(identityTypeId))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeCodeCookie = ResponseCookie.from("cas_identityTypeCode", encodeCookieValue(identityTypeCode))
                .httpOnly(true)
                .path("/")
                .build();
        ResponseCookie typeNameCookie = ResponseCookie.from("cas_identityTypeName", encodeCookieValue(identityTypeName))
                .httpOnly(true)
                .path("/")
                .build();

        String location = appendQueryParam(frontendUrl, "noPermission", "1");
        HttpHeaders headers = new HttpHeaders();
        headers.add("Location", location);
        headers.add(HttpHeaders.SET_COOKIE, realNameCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, studentNoCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, avatarCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeIdCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeCodeCookie.toString());
        headers.add(HttpHeaders.SET_COOKIE, typeNameCookie.toString());
        return ResponseEntity.status(302).headers(headers).build();
    }

    private String appendQueryParam(String url, String key, String value) {
        if (url == null || url.isBlank()) {
            return "?";
        }
        String join = url.contains("?") ? "&" : "?";
        return url + join + key + "=" + URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private String getChildTextContent(Node parent, String localName) {
        if (parent == null || !parent.hasChildNodes()) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (localName.equals(child.getLocalName()) || localName.equals(child.getNodeName())) {
                return child.getTextContent();
            }
        }
        return null;
    }

    private String encodeCookieValue(String value) {
        if (value == null) {
            return "";
        }
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private Node findChildNode(Node parent, String localName) {
        if (parent == null || !parent.hasChildNodes()) {
            return null;
        }
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child == null || child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            if (localName.equals(child.getLocalName()) || localName.equals(child.getNodeName())) {
                return child;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }
}

