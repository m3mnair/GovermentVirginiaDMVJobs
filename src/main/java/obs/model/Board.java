package obs.model;

import java.util.List;

public record Board(String id, String name, String startUrl, BoardKind kind) {
    public static final Board VIRGINIA = new Board(
            "virginia",
            "GovermentVirginiaDMVJobs",
            "https://www.jobs.virginia.gov/jobs/search",
            BoardKind.VIRGINIA);
    public static final Board GOVERNMENT = new Board(
            "government",
            "Goverment jobs",
            "https://www.governmentjobs.com/jobs?keyword=&location=",
            BoardKind.CARDS);
    public static final Board MONTGOMERY = new Board(
            "montgomery",
            "Montgomery County Government",
            "https://www.governmentjobs.com/careers/montgomerycountymd",
            BoardKind.CARDS);
    public static final Board LOUDOUN = new Board(
            "loudoun",
            "Loudoun County",
            "https://www.governmentjobs.com/careers/loudoun",
            BoardKind.CARDS);
    public static final Board FAIRFAX = new Board(
            "fairfax",
            "Fairfax County",
            "https://www.governmentjobs.com/careers/fairfaxcounty",
            BoardKind.CARDS);
    public static final Board DC = new Board(
            "dc",
            "DC Jobs",
            "https://careers.dc.gov/psc/erecruit/EMPLOYEE/HRMS/c/HRS_HRAM_FL.HRS_CG_SEARCH_FL.GBL?Page=HRS_APP_SCHJOB_FL&Action=U",
            BoardKind.DC);

    public static final List<Board> ALL = List.of(VIRGINIA, GOVERNMENT, MONTGOMERY, LOUDOUN, FAIRFAX, DC);

    public static Board byId(String id) {
        for (Board board : ALL) {
            if (board.id().equals(id)) {
                return board;
            }
        }
        return null;
    }
}
