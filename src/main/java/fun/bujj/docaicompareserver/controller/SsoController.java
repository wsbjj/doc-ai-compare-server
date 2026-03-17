package fun.bujj.docaicompareserver.controller;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.config.CasProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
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
import java.nio.charset.StandardCharsets;

/**
 * CAS 回调与票据校验：
 * - /sso/login：CAS 登录成功后回调此地址，校验 ticket 并在本系统中完成 Sa-Token 登录
 */
@Slf4j
@RestController
@RequestMapping("/sso")
@RequiredArgsConstructor
public class SsoController {

    private final CasProperties casProperties;

    private final RestClient restClient = RestClient.create();

    @GetMapping("/login")
    public ResponseEntity<Void> casLogin(@RequestParam(required = false) String ticket) {
        if (ticket == null || ticket.isBlank()) {
            log.warn("CAS 回调缺少 ticket 参数");
            // 没有 ticket 时，直接跳回 /auth/me 让前端重新走登录流程
            return ResponseEntity.status(302)
                    .header("Location", "/")
                    .build();
        }

        try {
            // 调用 CAS /serviceValidate 校验票据
            String service = URLEncoder.encode(casProperties.getServiceUrl(), StandardCharsets.UTF_8);
            String validateUrl = casProperties.getServerUrl()
                    + "/serviceValidate?service=" + service
                    + "&ticket=" + URLEncoder.encode(ticket, StandardCharsets.UTF_8);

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

                // TODO: 如有需要，可在此解析 attributes 并从数据库加载本地用户
                // 此处为最简单实现：直接使用 username 作为本地 loginId
                StpUtil.login(username);

                log.info("CAS 登录成功，username={}", username);
                return redirectHome();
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

    private ResponseEntity<Void> redirectHome() {
        return ResponseEntity.status(302)
                .header("Location", "/")
                .build();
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
}

