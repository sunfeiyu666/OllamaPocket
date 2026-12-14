package cn.suiwen.mobile;

/** Run with -ea. No Android runtime, live endpoint or model required. */
public final class RoleLengthTest {
    private static String visible(RoleLength plan, String raw) {
        String answer = new AnswerParts(raw,"",true).answer;
        String joined = plan.join(answer);
        return joined.substring(0,plan.end(joined));
    }

    public static void main(String[] args) {
        assert RoleLength.count("*抬手* \n星空！ABC 12 𠀀") == 10;
        for (int n : new int[]{200,300}) {
            RoleLength plan = new RoleLength(n);
            String first = visible(plan,"<thought>" + "略".repeat(300) + "</thought>" + "星".repeat(100) + "。");
            assert RoleLength.count(first) == 100;
            assert plan.next(first);
            assert plan.remaining() == n - 100;
            assert plan.instruction().contains("只补写" + (n-100));
            String second = "月".repeat(n - 100) + "。";
            String expected = first + "\n\n" + second;
            assert visible(plan,second).equals(expected);
            assert visible(plan,second).equals(expected); // same snapshot after connection loss
            assert visible(plan,first + second).equals(expected);
            assert visible(plan,second + "额外的一句。").equals(expected);
            assert !plan.next(expected);
        }
        RoleLength shortReply = new RoleLength(300);
        assert shortReply.next("夜色很美。");
        assert !shortReply.next(shortReply.join("夜色很美。"));
        RoleLength capped = new RoleLength(1000);
        for (int i=0;i<RoleLength.MAX_CONTINUATIONS;i++) assert capped.next("湖".repeat(100*(i+1)));
        assert !capped.next("湖".repeat(500));
        RoleLength near = new RoleLength(200);
        assert !near.next("风".repeat(190));
        String quote = "“" + "星".repeat(200) + "。”";
        assert visible(near,quote+"后文").equals(quote);
        String straight = "\"" + "星".repeat(200) + "。再看一眼！\"";
        assert visible(near,straight+"后文").equals(straight);
        String nested = "“他说" + straight + "我记得。”";
        assert visible(near,nested+"后文").equals(nested);
        String action = "*" + "云".repeat(200) + "。*";
        assert visible(near,action+"后文").equals(action);
        assert visible(near,"字".repeat(213)).length()==213;
        String start = "北方的星光。月光照亮安静的山顶天文台。";
        RoleLength replay = new RoleLength(200);
        assert replay.next(start);
        assert replay.join("月光照亮安静").equals(start);
        assert replay.join("月光照亮安静的山顶天文台。云散了。").equals(start+"\n\n云散了。");
        System.out.println("RoleLength tests passed");
    }
}
