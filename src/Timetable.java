import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

final class Timetable {
    private Timetable() {}
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "timetable-solver"); t.setDaemon(true); return t;
    });
    private static final Map<Long, Job> jobs = new HashMap<>();
    private static final class Job {
        volatile Map<String,Object> result = Map.of("status","running");
        volatile Future<?> future;
    }

    static void init() throws SQLException {
        Database.execute("""
            CREATE TABLE IF NOT EXISTS timetable_plans (
              academic_year_id INTEGER PRIMARY KEY REFERENCES academic_years(id) ON DELETE CASCADE,
              revision INTEGER NOT NULL DEFAULT 0,
              draft TEXT NOT NULL,
              published TEXT
            )
            """);
    }
    static long number(Object value) {
        if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() != n.longValue())
            throw new IllegalArgumentException("عدد صحیح مورد نیاز است.");
        return n.longValue();
    }
    static int integer(Object value, int min, int max) {
        long n=number(value);
        if(n<min || n>max) throw new IllegalArgumentException("عدد خارج از محدوده مجاز است.");
        return (int)n;
    }
    static long id(Map<String,Object> m, String key) { return number(m.get(key)); }
    @SuppressWarnings("unchecked")
    static Map<String,Object> object(Object value) {
        if (!(value instanceof Map<?,?>)) throw new IllegalArgumentException("ساختار اطلاعات برنامه معتبر نیست.");
        return (Map<String,Object>)value;
    }
    static List<?> list(Object value) {
        if (!(value instanceof List<?> l)) throw new IllegalArgumentException("فهرست اطلاعات معتبر نیست.");
        return l;
    }
    static List<Map<String,Object>> rows(Object value) { return list(value).stream().map(Timetable::object).toList(); }
    static boolean flag(Map<String,Object> m,String key) { return Boolean.TRUE.equals(m.get(key)); }
    static String string(Object o) { return o==null?"":o.toString(); }
    static Map<String,Object> empty() {
        return Map.of("periods",List.of(6,6,6,6,6,6),"curriculum",List.of(),"qualifications",List.of(),
                "teachers",List.of(),"entries",List.of(),"assignments",List.of(),"shifts",List.of());
    }
    private static Map<String,Object> stored(Connection conn,long year) throws SQLException {
        if(Database.queryList(conn,"SELECT id FROM academic_years WHERE id=?",year).isEmpty())
            throw new IllegalArgumentException("سال تحصیلی یافت نشد.");
        var rs=Database.queryList(conn,"SELECT * FROM timetable_plans WHERE academic_year_id=?",year);
        if(rs.isEmpty()) return Map.of("revision",0,"draft",empty());
        var row=rs.getFirst();
        var result=new LinkedHashMap<String,Object>();
        result.put("revision",row.get("revision"));
        result.put("draft",MiniJson.parseObject((String)row.get("draft")));
        if(row.get("published")!=null) result.put("published",MiniJson.parseObject((String)row.get("published")));
        return result;
    }
    static Map<String,Object> load(long year) throws SQLException {
        try(Connection conn=Database.connect()) {return stored(conn,year);}
    }
    private static TimetableSolver.Problem problem(Connection conn,long year,Map<String,Object> draft) throws SQLException {
        var classes=Database.queryList(conn,"SELECT id,name,grade_level,shift FROM classes WHERE academic_year_id=? ORDER BY id",year);
        var teachers=Database.queryList(conn,"SELECT id,full_name FROM teachers ORDER BY id");
        var subjects=Database.queryList(conn,"SELECT id,name FROM subjects ORDER BY id");
        return new TimetableSolver.Problem(draft,classes,teachers,subjects);
    }
    private static List<Map<String,Object>> obsolete(Connection conn,long year,TimetableSolver.Problem p) throws SQLException {
        return Database.queryList(conn,"""
            SELECT cs.id,cs.class_id,cs.subject_id,
              EXISTS(SELECT 1 FROM grades g WHERE g.class_subject_id=cs.id) AS has_grades
            FROM class_subjects cs JOIN classes c ON c.id=cs.class_id
            WHERE c.academic_year_id=?
            """,year).stream().filter(r->!p.needs.containsKey(new TimetableSolver.Course(id(r,"class_id"),id(r,"subject_id")))).toList();
    }
    private static Map<String,Object> validation(Connection conn,long year,TimetableSolver.Problem p) throws SQLException {
        var result=new LinkedHashMap<>(p.validate(false));
        var obsolete=obsolete(conn,year,p);
        var errors=new ArrayList<String>();
        for(Object error:list(result.get("errors"))) errors.add(string(error));
        int removable=0;
        for(var row:obsolete) {
            if(number(row.get("has_grades"))!=0) errors.add("مضمون دارای نمرات ثبت‌شده خارج از نصاب است: "+
                p.label(new TimetableSolver.Course(id(row,"class_id"),id(row,"subject_id"))));
            else removable++;
        }
        result.put("errors",errors);
        result.put("valid",errors.isEmpty()&&list(result.get("missing")).isEmpty());
        result.put("removable_connections",removable);
        return result;
    }
    static Map<String,Object> validate(long year,Map<String,Object> draft) throws SQLException {
        try(Connection conn=Database.connect()) {return validation(conn,year,problem(conn,year,draft));}
    }
    static Map<String,Object> save(long year,long revision,Map<String,Object> draft,boolean publish) throws SQLException {
        return Database.writeTransaction(conn -> {
            var old=stored(conn,year);
            if(number(old.get("revision"))!=revision) throw new IllegalArgumentException("پیش‌نویس تغییر کرده است؛ صفحه را دوباره بارگذاری کنید.");
            var p=problem(conn,year,draft);
            var validation=validation(conn,year,p);
            if(publish && !Boolean.TRUE.equals(validation.get("valid")))
                throw new IllegalArgumentException("برنامه با محدودیت‌های درسی سازگار نیست.");
            if(publish) {
                for(var row:obsolete(conn,year,p)) Database.execute(conn,"DELETE FROM class_subjects WHERE id=?",id(row,"id"));
                var assignments=new LinkedHashMap<TimetableSolver.Course,Long>();
                for(var e:p.entries) assignments.put(e.course(),e.teacher());
                for(var e:assignments.entrySet()) Database.execute(conn,"""
                    INSERT INTO class_subjects(class_id,subject_id,teacher_id) VALUES(?,?,?)
                    ON CONFLICT(class_id,subject_id) DO UPDATE SET teacher_id=excluded.teacher_id,
                    updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')
                    """,e.getKey().classId(),e.getKey().subjectId(),e.getValue());
            }
            String json=MiniJson.stringify(draft);
            Database.execute(conn,"""
                INSERT INTO timetable_plans(academic_year_id,revision,draft,published) VALUES(?,1,?,?)
                ON CONFLICT(academic_year_id) DO UPDATE SET revision=revision+1,draft=excluded.draft,
                published=COALESCE(excluded.published,timetable_plans.published)
                """,year,json,publish?json:null);
            return stored(conn,year);
        });
    }
    static synchronized Map<String,Object> generate(long year,Map<String,Object> draft) throws SQLException {
        if(jobs.values().stream().anyMatch(j->"running".equals(j.result.get("status"))))
            throw new IllegalArgumentException("یک برنامه در حال محاسبه است.");
        TimetableSolver.Problem p;
        try(Connection conn=Database.connect()) {p=problem(conn,year,draft);}
        var job=new Job();
        jobs.put(year,job);
        job.future=WORKER.submit(()->{
            try {
                var result=p.solve();
                if(!Thread.currentThread().isInterrupted()) job.result=result;
            } catch(Exception e) {
                if(!Thread.currentThread().isInterrupted()) job.result=Map.of("status","error","message",
                    e.getMessage()==null?"محاسبه برنامه ناموفق بود.":e.getMessage());
            }
        });
        return job.result;
    }
    static synchronized void reset() {
        for(var job:jobs.values()) if(job.future!=null) job.future.cancel(true);
        jobs.clear();
    }
    static synchronized Map<String,Object> status(long year) {
        var job=jobs.get(year);
        return job==null?Map.of("status","idle"):job.result;
    }
    static synchronized Map<String,Object> cancel(long year) {
        var job=jobs.get(year);
        if(job!=null && "running".equals(job.result.get("status"))) {
            job.result=Map.of("status","cancelled");
            job.future.cancel(true);
        }
        return status(year);
    }
}
