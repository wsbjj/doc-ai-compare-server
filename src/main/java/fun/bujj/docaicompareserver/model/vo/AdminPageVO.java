package fun.bujj.docaicompareserver.model.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class AdminPageVO<T> {
    private List<T> records;
    private long total;
    private int page;
    private int size;
}
