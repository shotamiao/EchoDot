package me.echodot.presence;
import java.util.Arrays;
public class QuickCaptureTest {
    public static void main(String[] args){
        assert QuickCapture.lines("  \r\n").isEmpty();
        assert QuickCapture.lines("　牛奶　\n　\n　面包").equals(Arrays.asList("牛奶","面包"));
        assert QuickCapture.lines("  取快递\r\n 买牛奶\r还书 ").equals(Arrays.asList("取快递","买牛奶","还书"));
        assert QuickCapture.lines("第一段\n  \n第二段").equals(Arrays.asList("第一段 第二段"));
        assert QuickCapture.lines("https://example.org/a?a=1&b=2").size()==1;
        String longTitle="文".repeat(95)+"🌱测试";
        assert QuickCapture.title(longTitle).equals("文".repeat(95));
        System.out.println("Quick capture split and Unicode title OK");
    }
}
