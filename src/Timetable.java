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
        var draft=MiniJson.parseObject((String)row.get("draft"));
        int removed=pruneDraft(conn,year,draft);
        result.put("draft",draft);
        if(removed>0)result.put("removed_references",removed);
        if(row.get("published")!=null) {
            var published=MiniJson.parseObject((String)row.get("published"));
            result.put("published",published);
            result.put("published_stale",stale(conn,year,published));
        }
        return result;
    }
    private static int pruneDraft(Connection conn,long year,Map<String,Object> draft) throws SQLException {
        var classes=new HashMap<Long,String>();
        for(var c:Database.queryList(conn,"SELECT id,grade_level FROM classes WHERE academic_year_id=?",year))
            classes.put(id(c,"id"),string(c.get("grade_level")));
        var teachers=new HashSet<Long>();
        for(var t:Database.queryList(conn,"SELECT id FROM teachers"))teachers.add(id(t,"id"));
        var subjects=new HashSet<Long>();
        for(var t:Database.queryList(conn,"SELECT id FROM subjects"))subjects.add(id(t,"id"));
        int removed=0;
        for(String key:List.of("curriculum","qualifications","teachers","entries","assignments")){
            var records=new ArrayList<Map<String,Object>>();
            for(var row:rows(draft.get(key))){
                if((row.containsKey("teacher_id")&&!teachers.contains(id(row,"teacher_id")))||
                   (row.containsKey("subject_id")&&!subjects.contains(id(row,"subject_id")))||
                   (row.containsKey("class_id")&&!classes.containsKey(id(row,"class_id")))){removed++;continue;}
                if(key.equals("teachers")){
                    var copy=new LinkedHashMap<>(row);
                    var allowed=list(row.get("classes"));
                    var remaining=allowed.stream().filter(c->classes.containsKey(number(c))).toList();
                    if(!allowed.isEmpty())copy.put("restrict_classes",true);
                    removed+=allowed.size()-remaining.size();copy.put("classes",remaining);records.add(copy);
                }else records.add(row);
            }
            draft.put(key,records);
        }
        return removed;
    }
    private static String structure(TimetableSolver.Problem p) {
        return MiniJson.stringify(p.classes.values().stream().map(c->List.of(id(c,"id"),
            string(c.get("grade_level")),string(c.get("shift")))).toList());
    }
    private static boolean stale(Connection conn,long year,Map<String,Object> published) throws SQLException {
        try {
            var p=problem(conn,year,published);
            if(published.containsKey("structure")&&!structure(p).equals(published.get("structure")))return true;
            if(!Boolean.TRUE.equals(p.validate(true).get("valid")))return true;
            var expected=new HashMap<TimetableSolver.Course,Long>();
            for(var e:p.entries)expected.put(e.course(),e.teacher());
            var actual=new HashMap<TimetableSolver.Course,Long>();
            for(var row:Database.queryList(conn,"SELECT cs.class_id,cs.subject_id,cs.teacher_id FROM class_subjects cs JOIN classes c ON c.id=cs.class_id WHERE c.academic_year_id=?",year)) {
                if(row.get("teacher_id")==null)return true;
                actual.put(new TimetableSolver.Course(id(row,"class_id"),id(row,"subject_id")),id(row,"teacher_id"));
            }
            return !expected.equals(actual);
        } catch(IllegalArgumentException e){return true;}
    }
    static Map<String,Object> personal(long year,long teacher) throws SQLException {
        try(Connection conn=Database.connect()) {
            var stored=stored(conn,year);
            if(!stored.containsKey("published"))return Map.of("status","unpublished");
            if(Boolean.TRUE.equals(stored.get("published_stale")))return Map.of("status","stale");
            var plan=object(stored.get("published"));
            var p=problem(conn,year,plan);
            var entries=new ArrayList<Map<String,Object>>();
            for(var e:p.entries)if(e.teacher()==teacher)entries.add(Map.of(
                "day",e.day(),"period",e.period()+p.offset(e.course().classId()),
                "class_name",p.name(p.classes.get(e.course().classId())),
                "subject_name",p.name(p.subjects.get(e.course().subjectId()))));
            int offset=p.classes.keySet().stream().mapToInt(p::offset).max().orElse(0);
            return Map.of("status","published","periods",Arrays.stream(p.periods).map(n->n==0?0:n+offset).boxed().toList(),"entries",entries);
        }
    }
    static Map<String,Object> report(long year) throws SQLException {
        try(Connection conn=Database.connect()) {
            var stored=stored(conn,year);
            if(!stored.containsKey("published"))return Map.of("status","unpublished");
            if(Boolean.TRUE.equals(stored.get("published_stale")))return Map.of("status","stale");
            var plan=object(stored.get("published"));
            var p=problem(conn,year,plan);
            var names=new HashMap<Long,String>();
            for(var teacher:rows(plan.get("teachers"))) {
                String name=string(teacher.get("display_name"));
                if(!name.isBlank())names.put(id(teacher,"teacher_id"),name);
            }
            var entries=new ArrayList<Map<String,Object>>();
            for(var e:p.entries)entries.add(Map.of(
                "day",e.day(),"period",e.period(),"absolute_period",e.period()+p.offset(e.course().classId()),
                "class_id",e.course().classId(),"teacher_id",e.teacher(),
                "class_name",p.name(p.classes.get(e.course().classId())),
                "subject_name",p.name(p.subjects.get(e.course().subjectId())),
                "teacher_name",names.getOrDefault(e.teacher(),p.teacherName(e.teacher()))));
            int offset=p.classes.keySet().stream().mapToInt(p::offset).max().orElse(0);
            return Map.of("status","published","periods",Arrays.stream(p.periods).boxed().toList(),
                "staff_periods",Arrays.stream(p.periods).map(n->n==0?0:n+offset).boxed().toList(),
                "entries",entries,"classes",p.classes.values(),"teachers",p.teachers.values());
        }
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
        var current=new HashMap<TimetableSolver.Course,Map<String,Object>>();
        for(var row:Database.queryList(conn,"SELECT cs.class_id,cs.subject_id,cs.teacher_id FROM class_subjects cs JOIN classes c ON c.id=cs.class_id WHERE c.academic_year_id=?",year))
            current.put(new TimetableSolver.Course(id(row,"class_id"),id(row,"subject_id")),row);
        var proposed=new LinkedHashMap<TimetableSolver.Course,Long>();
        for(var e:p.entries)proposed.putIfAbsent(e.course(),e.teacher());
        var changes=new ArrayList<Map<String,Object>>();
        for(var e:proposed.entrySet()) {
            var before=current.get(e.getKey());
            Long old=before==null||before.get("teacher_id")==null?null:id(before,"teacher_id");
            if(!Objects.equals(old,e.getValue()))changes.add(Map.of("course",p.label(e.getKey()),
                "before",old==null?"—":p.teacherName(old),"after",p.teacherName(e.getValue())));
        }
        for(var row:obsolete)changes.add(Map.of("course",p.label(new TimetableSolver.Course(id(row,"class_id"),id(row,"subject_id"))),
            "before","اتصال موجود","after","حذف اتصال"));
        result.put("changes",changes);
        var plans=Database.queryList(conn,"SELECT published FROM timetable_plans WHERE academic_year_id=?",year);
        if(!plans.isEmpty()&&plans.getFirst().get("published")!=null) {
            var previous=MiniJson.parseObject((String)plans.getFirst().get("published"));
            result.put("published_stale",stale(conn,year,previous));
            var oldSlots=new HashMap<TimetableSolver.Position,Map<String,Object>>();
            for(var e:rows(previous.get("entries")))oldSlots.put(new TimetableSolver.Position(id(e,"class_id"),
                integer(e.get("day"),0,5),integer(e.get("period"),0,15)),e);
            var slotChanges=new ArrayList<Map<String,Object>>();
            for(var e:p.entries){
                var key=new TimetableSolver.Position(e.course().classId(),e.day(),e.period());
                var old=oldSlots.remove(key);
                if(old==null||id(old,"subject_id")!=e.course().subjectId()||id(old,"teacher_id")!=e.teacher()){
                    String before=old==null?"—":p.name(p.subjects.get(id(old,"subject_id")))+" / "+p.teacherName(id(old,"teacher_id"));
                    slotChanges.add(Map.of("class",p.name(p.classes.get(e.course().classId())),"day",e.day(),"period",e.period(),
                        "before",before,"after",p.name(p.subjects.get(e.course().subjectId()))+" / "+p.teacherName(e.teacher())));
                }
            }
            for(var item:oldSlots.entrySet()){
                var old=item.getValue();var key=item.getKey();
                slotChanges.add(Map.of("class",p.name(p.classes.get(key.resource())),"day",key.day(),"period",key.period(),
                    "before",p.name(p.subjects.get(id(old,"subject_id")))+" / "+p.teacherName(id(old,"teacher_id")),"after","—"));
            }
            result.put("slot_changes",slotChanges);
        }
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
            var snapshot=new LinkedHashMap<>(draft);
            snapshot.put("structure",structure(p));
            Database.execute(conn,"""
                INSERT INTO timetable_plans(academic_year_id,revision,draft,published) VALUES(?,1,?,?)
                ON CONFLICT(academic_year_id) DO UPDATE SET revision=revision+1,draft=excluded.draft,
                published=COALESCE(excluded.published,timetable_plans.published)
                """,year,json,publish?MiniJson.stringify(snapshot):null);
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
