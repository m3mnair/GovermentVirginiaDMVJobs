# GovermentVirginiaDMVJobs

GovermentVirginiaDMVJobs is a local observer for public government job boards. It opens Chromium through Playwright, reads one page at a time, and stores the listings in a grid and a SQLite database. A small web console listens on port **8743**. The desktop window shows the same desk.

It is an independent tool. It is not affiliated with the Commonwealth of Virginia, NEOGOV, or the District of Columbia.

## Boards

| Name | Where it starts |
| --- | --- |
| GovermentVirginiaDMVJobs | https://www.jobs.virginia.gov/jobs/search |
| Goverment jobs | https://www.governmentjobs.com/jobs?keyword=&location= |
| Montgomery County Government | https://www.governmentjobs.com/careers/montgomerycountymd |
| Loudoun County | https://www.governmentjobs.com/careers/loudoun |
| Fairfax County | https://www.governmentjobs.com/careers/fairfaxcounty |
| DC Jobs | https://careers.dc.gov/psc/erecruit/EMPLOYEE/HRMS/c/HRS_HRAM_FL.HRS_CG_SEARCH_FL.GBL?Page=HRS_APP_SCHJOB_FL&Action=U |

Virginia Jobs: the observer clears the search box and clicks **Search**. Every board then follows **Next** (`>`, `›`, or a Next button) until that control is missing or disabled. DC Jobs expands each row and keeps going until the end of the list. Pages are five seconds apart. A maintenance page is written to the log instead of being treated as an empty board.

## Run modes

- **Manual** waits until you press Run.
- **Automatic** arms itself, waits about 45 seconds, then repeats on the interval you set (default 12 hours, minimum 60 minutes).
- **Overnight** starts at **4:00 AM Eastern** and stops by **7:00 AM Eastern**. Listings already saved stay in the grid. The next morning continues from the last page when Resume is checked.
- **Polling** refetches the selected boards at **11:59 AM Eastern** and **3:00 PM Eastern**. Each finished board is compared with the listings already saved. The Changes list shows new listings, fields that changed, and listings that are no longer on the board. A partial run, such as a page limit or Stop, records new and updated rows and leaves listings that were not visited in the grid.

Leave the page limit empty to follow Next until it disappears. A number captures only that many pages, which is the right way to try a board.

## Run it

Java 17 or newer and Maven are required. Chrome is used when it is installed; otherwise Playwright uses its own Chromium (`mvn -q exec:java -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install chromium"`).

```sh
./run.sh
```

Or:

```sh
mvn -q -DskipTests package
java -jar target/govermentvirginiadmvjobs.jar
```

On the computer that runs the program, open http://127.0.0.1:8743 . The same desk is available to a PC or a tablet on the local network. The startup log prints those addresses, and the Clients panel lists them. The desktop window opens unless you pass `-Dobs.nogui=true`.

Searches always run in the browser on the host computer. That is the server extension. A tablet cannot install a Chrome extension, and it does not need one.

The database file is `data/govermentvirginiadmvjobs.db`.

## Web version and the extension

The console shows **Web version 1.0.0**, **Server extension** while searches run on the host, and whether a client Chrome extension is connected.

The client extension is optional, and only on a PC with Chrome:

1. Open the desk and choose **Download the extension**, or use the `extension` folder on the host.
2. Open `chrome://extensions`.
3. Turn on Developer mode.
4. Choose **Load unpacked** and select that folder.
5. The extension name is **GovermentVirginiaDMVJobs**. Open the desk in that Chrome so it learns the server address. Its popup shows the web version.

If that Chrome extension is not installed, the server extension still runs the searches.

## Database and log

- **Upload database** replaces listings with a SQLite file that has a `jobs` table.
- **Import** merges a CSV or JSON file into the current listings.
- **Delete listings** removes saved jobs and keeps the log. The web console asks you to confirm.
- **Download log** saves `GovermentVirginiaDMVJobs-log.txt`, including maintenance pages and layout changes.
- **Download database** and **Download CSV** copy what is in the grid.

## Useful switches

| Switch | Meaning |
| --- | --- |
| `-Dobs.port=8743` | Server port |
| `-Dobs.db=data/govermentvirginiadmvjobs.db` | SQLite file |
| `-Dobs.delaySeconds=5` | Pause between pages |
| `-Dobs.nogui=true` | Web console only |
| `-Dobs.bind=0.0.0.0` | Address the desk listens on. `127.0.0.1` keeps it on this computer only. |
