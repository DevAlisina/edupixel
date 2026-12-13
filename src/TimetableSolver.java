import java.util.*;

final class TimetableSolver {
    private TimetableSolver() {}
    record Course(long classId,long subjectId) {}
    record Entry(Course course,long teacher,int day,int period,boolean locked) {
        Map<String,Object> json() {return Map.of("class_id",course.classId(),"subject_id",course.subjectId(),
            "teacher_id",teacher,"day",day,"period",period,"locked",locked);}
    }
    record Qualification(long teacher,long subject,String grade) {}
    record Position(long resource,int day,int period) {}
    record Teacher(int daily,int weekly,Set<Long> classes,Set<Integer> unavailable) {}
    static final class Problem {
        final int[] periods;
        final int slots;
        final Map<Long,Map<String,Object>> classes=new LinkedHashMap<>(),teachers=new LinkedHashMap<>(),subjects=new LinkedHashMap<>();
        final Map<String,Integer> offsets=new HashMap<>();
        final Map<Course,Integer> needs=new LinkedHashMap<>();
        final Set<Qualification> qualifications=new HashSet<>();
        final Map<Long,Teacher> policies=new LinkedHashMap<>();
        final Map<Course,Long> fixedTeachers=new HashMap<>();
        final List<Entry> entries=new ArrayList<>();
        final List<String> errors=new ArrayList<>();
        final Map<Course,List<Long>> candidates=new LinkedHashMap<>();

        Problem(Map<String,Object> draft,List<Map<String,Object>> classRows,List<Map<String,Object>> teacherRows,List<Map<String,Object>> subjectRows) {
            for(var row:classRows) classes.put(Timetable.id(row,"id"),row);
            for(var row:teacherRows) teachers.put(Timetable.id(row,"id"),row);
            for(var row:subjectRows) subjects.put(Timetable.id(row,"id"),row);
            var days=Timetable.list(draft.get("periods"));
            if(days.size()!=6) throw new IllegalArgumentException("شش روز آموزشی تعیین کنید.");
            periods=days.stream().mapToInt(v->Timetable.integer(v,0,16)).toArray();
            slots=Arrays.stream(periods).sum();
            if(slots==0) throw new IllegalArgumentException("حداقل یک زنگ درسی تعیین کنید.");
            for(var row:Timetable.rows(draft.get("shifts"))) {
                String shift=Timetable.string(row.get("shift"));
                if(offsets.putIfAbsent(shift,Timetable.integer(row.get("offset"),0,48))!=null)
                    throw new IllegalArgumentException("نوبت تکراری است.");
            }
            var gradeNeeds=new HashMap<String,Map<Long,Integer>>();
            for(var row:Timetable.rows(draft.get("curriculum"))) {
                String grade=Timetable.string(row.get("grade"));
                long subject=Timetable.id(row,"subject_id");
                int hours=Timetable.integer(row.get("hours"),0,96);
                if(!subjects.containsKey(subject)||grade.isBlank()) throw new IllegalArgumentException("مضمون یا پایه معتبر نیست.");
                if(gradeNeeds.computeIfAbsent(grade,k->new LinkedHashMap<>()).putIfAbsent(subject,hours)!=null)
                    throw new IllegalArgumentException("نصاب تکراری است.");
            }
            for(var c:classes.entrySet()) {
                var curriculum=gradeNeeds.getOrDefault(grade(c.getKey()),Map.of());
                int total=curriculum.values().stream().mapToInt(Integer::intValue).sum();
                if(total>slots) errors.add("نصاب "+name(c.getValue())+" بیش از ظرفیت صنف است.");
                if(total==0) errors.add("نصاب "+name(c.getValue())+" تعیین نشده است.");
                for(var subject:curriculum.entrySet()) if(subject.getValue()>0)
                    needs.put(new Course(c.getKey(),subject.getKey()),subject.getValue());
            }
            for(var row:Timetable.rows(draft.get("qualifications"))) {
                long teacher=Timetable.id(row,"teacher_id"),subject=Timetable.id(row,"subject_id");
                String grade=Timetable.string(row.get("grade"));
                if(!teachers.containsKey(teacher)||!subjects.containsKey(subject)||grade.isBlank())
                    throw new IllegalArgumentException("صلاحیت تدریس معتبر نیست.");
                qualifications.add(new Qualification(teacher,subject,grade));
            }
            for(var row:Timetable.rows(draft.get("teachers"))) {
                long teacher=Timetable.id(row,"teacher_id");
                if(!teachers.containsKey(teacher)) throw new IllegalArgumentException("استاد یافت نشد.");
                var allowed=new HashSet<Long>();
                for(var c:Timetable.list(row.get("classes"))) {
                    long classId=Timetable.number(c);
                    if(!classes.containsKey(classId)) throw new IllegalArgumentException("صنف مجاز یافت نشد.");
                    allowed.add(classId);
                }
                var unavailable=new HashSet<Integer>();
                for(var v:Timetable.list(row.get("unavailable"))) unavailable.add(Timetable.integer(v,0,383));
                if(policies.putIfAbsent(teacher,new Teacher(Timetable.integer(row.get("daily"),0,64),
                    Timetable.integer(row.get("weekly"),0,384),allowed,unavailable))!=null)
                    throw new IllegalArgumentException("تنظیم استاد تکراری است.");
            }
            for(long t:teachers.keySet()) policies.putIfAbsent(t,new Teacher(64,384,Set.of(),Set.of()));
            for(var row:Timetable.rows(draft.get("assignments"))) {
                var c=course(row);
                long teacher=Timetable.id(row,"teacher_id");
                if(!needs.containsKey(c)||!teachers.containsKey(teacher)||fixedTeachers.putIfAbsent(c,teacher)!=null)
                    throw new IllegalArgumentException("تخصیص ثابت معتبر نیست.");
            }
            for(var row:Timetable.rows(draft.get("entries"))) {
                var c=course(row);
                entries.add(new Entry(c,Timetable.id(row,"teacher_id"),Timetable.integer(row.get("day"),0,5),
                    Timetable.integer(row.get("period"),0,15),Timetable.flag(row,"locked")));
            }
            for(var c:needs.keySet()) {
                var possible=teachers.keySet().stream().filter(t->eligible(c,t)).toList();
                candidates.put(c,possible);
                if(possible.isEmpty()) errors.add("استاد واجد صلاحیت برای "+label(c)+" وجود ندارد.");
            }
            if(classes.isEmpty()) errors.add("برای این سال تحصیلی صنفی ثبت نشده است.");
        }
        Course course(Map<String,Object> row) {return new Course(Timetable.id(row,"class_id"),Timetable.id(row,"subject_id"));}
        String grade(long c) {return Timetable.string(classes.get(c).get("grade_level"));}
        int offset(long c) {return offsets.getOrDefault(Timetable.string(classes.get(c).get("shift")),0);}
        String name(Map<String,Object> row) {return row==null?"؟":Timetable.string(row.get("name"));}
        String teacherName(long id) {return teachers.containsKey(id)?Timetable.string(teachers.get(id).get("full_name")):"؟";}
        String label(Course c) {return name(classes.get(c.classId()))+" — "+name(subjects.get(c.subjectId()));}
        boolean eligible(Course c,long t) {
            var p=policies.get(t);
            return p!=null && qualifications.contains(new Qualification(t,c.subjectId(),grade(c.classId())))
                && (p.classes().isEmpty()||p.classes().contains(c.classId()))
                && (!fixedTeachers.containsKey(c)||fixedTeachers.get(c)==t);
        }
        final class State {
            final Map<Position,Entry> classSlots=new HashMap<>(),teacherSlots=new HashMap<>();
            final Map<Course,Long> assigned=new HashMap<>();
            final Map<Course,Integer> count=new HashMap<>();
            final Map<Long,Integer> load=new HashMap<>();
            final Map<Position,Integer> dayLoad=new HashMap<>();
            final List<Entry> result=new ArrayList<>();
            String check(Entry e) {
                Course c=e.course(); long t=e.teacher();
                if(!needs.containsKey(c)) return "مضمون خارج از نصاب: "+label(c);
                if(!eligible(c,t)) return "استاد "+teacherName(t)+" برای "+label(c)+" مجاز نیست.";
                if(e.period()>=periods[e.day()]) return "زنگ خارج از محدوده: "+label(c);
                int absolute=offset(c.classId())+e.period();
                if(policies.get(t).unavailable().contains(e.day()*64+absolute)) return "استاد در این زنگ حضور ندارد: "+teacherName(t);
                if(classSlots.containsKey(new Position(c.classId(),e.day(),e.period()))) return "تداخل صنف: "+label(c);
                if(teacherSlots.containsKey(new Position(t,e.day(),absolute))) return "تداخل استاد: "+teacherName(t);
                if(assigned.containsKey(c)&&assigned.get(c)!=t) return "استاد مضمون باید در تمام زنگ‌ها یکسان باشد: "+label(c);
                if(count.getOrDefault(c,0)>=needs.get(c)) return "تعداد زنگ بیش از نصاب: "+label(c);
                if(load.getOrDefault(t,0)>=policies.get(t).weekly()||dayLoad.getOrDefault(new Position(t,e.day(),0),0)>=policies.get(t).daily())
                    return "ظرفیت استاد تکمیل شده است: "+teacherName(t);
                return null;
            }
            void add(Entry e) {
                Course c=e.course(); long t=e.teacher();
                classSlots.put(new Position(c.classId(),e.day(),e.period()),e);
                teacherSlots.put(new Position(t,e.day(),offset(c.classId())+e.period()),e);
                assigned.put(c,t);count.merge(c,1,Integer::sum);load.merge(t,1,Integer::sum);
                dayLoad.merge(new Position(t,e.day(),0),1,Integer::sum);result.add(e);
            }
        }
        Map<String,Object> validate(boolean complete) {
            var issues=new ArrayList<>(errors);
            var state=new State();
            for(var e:entries) {
                String error=state.check(e);
                if(error==null) state.add(e); else issues.add(error);
            }
            var missing=new ArrayList<Map<String,Object>>();
            int demand=0;
            for(var n:needs.entrySet()) {
                demand+=n.getValue();
                int left=n.getValue()-state.count.getOrDefault(n.getKey(),0);
                if(left>0) missing.add(Map.of("class_id",n.getKey().classId(),"subject_id",n.getKey().subjectId(),"hours",left));
            }
            int[] capacity=new int[6];
            for(int day=0;day<6;day++) {
                final int d=day;
                for(var t:policies.entrySet()) {
                    var available=new HashSet<Integer>();
                    for(var c:needs.keySet()) if(eligible(c,t.getKey()))
                        for(int p=0;p<periods[d];p++) {
                            int absolute=offset(c.classId())+p;
                            if(!t.getValue().unavailable().contains(d*64+absolute)) available.add(absolute);
                        }
                    capacity[d]+=Math.min(t.getValue().daily(),available.size());
                }
            }
            int weekly=0;
            for(var t:policies.entrySet()) {
                int sum=0;
                for(int d=0;d<6;d++) {
                    var available=new HashSet<Integer>();
                    for(var c:needs.keySet()) if(eligible(c,t.getKey()))
                        for(int p=0;p<periods[d];p++) if(!t.getValue().unavailable().contains(d*64+offset(c.classId())+p))
                            available.add(offset(c.classId())+p);
                    sum+=Math.min(t.getValue().daily(),available.size());
                }
                weekly+=Math.min(sum,t.getValue().weekly());
            }
            return Map.of("valid",issues.isEmpty()&&missing.isEmpty(),"errors",issues,"missing",missing,
                "demand",demand,"scheduled",state.result.size(),"capacity",weekly,"daily_capacity",Arrays.stream(capacity).boxed().toList());
        }
        List<Entry> options(State state,Course c,long t) {
            var options=new ArrayList<Entry>();
            for(int d=0;d<6;d++) for(int p=0;p<periods[d];p++) {
                var e=new Entry(c,t,d,p,false);
                if(state.check(e)==null) options.add(e);
            }
            return options;
        }
        Map<String,Object> solve() {
            var initial=new State();
            var problems=new ArrayList<>(errors);
            for(var e:entries) if(e.locked()) {
                String error=initial.check(e);
                if(error==null) initial.add(e); else problems.add(error);
            }
            if(!problems.isEmpty()) return Map.of("status","invalid","errors",problems);
            // A bounded randomized constructive search chooses constrained courses first.
            // Each candidate is complete before it is returned; exhaustion is not a proof of infeasibility.
            long deadline=System.nanoTime()+TimeUnitSeconds.TEN;
            var random=new Random();
            List<Entry> best=List.of();
            for(int attempt=0;attempt<400 && System.nanoTime()<deadline&&!Thread.currentThread().isInterrupted();attempt++) {
                var state=new State();initial.result.forEach(state::add);
                var order=new ArrayList<>(needs.keySet());
                Collections.shuffle(order,random);
                order.sort(Comparator.comparingDouble(c->(double)candidates.get(c).size()/needs.get(c)));
                boolean failed=false;
                for(var c:order) {
                    if(System.nanoTime()>=deadline||Thread.currentThread().isInterrupted()) {failed=true;break;}
                    int remaining=needs.get(c)-state.count.getOrDefault(c,0);
                    if(remaining==0) continue;
                    var eligible=new ArrayList<>(candidates.get(c));
                    if(state.assigned.containsKey(c)) eligible.removeIf(t->!t.equals(state.assigned.get(c)));
                    Collections.shuffle(eligible,random);
                    eligible.sort(Comparator.comparingInt(t->state.load.getOrDefault(t,0)));
                    Long chosen=null;
                    for(long t:eligible) {
                        var policy=policies.get(t);
                        if(policy.weekly()-state.load.getOrDefault(t,0)<remaining) continue;
                        var opts=options(state,c,t);
                        int capacity=0;
                        for(int d=0;d<6;d++) {
                            final int day=d;
                            capacity+=Math.min(policy.daily()-state.dayLoad.getOrDefault(new Position(t,d,0),0),
                                (int)opts.stream().filter(e->e.day()==day).count());
                        }
                        if(capacity>=remaining) {chosen=t;break;}
                    }
                    if(chosen==null) {failed=true;break;}
                    for(int i=0;i<remaining;i++) {
                        var opts=options(state,c,chosen);
                        if(opts.isEmpty()) {failed=true;break;}
                        Collections.shuffle(opts,random);
                        int[] distribution=new int[6];
                        for(var existing:state.result) if(existing.course().equals(c)) distribution[existing.day()]++;
                        opts.sort(Comparator.comparingInt(e->distribution[e.day()]));
                        state.add(opts.getFirst());
                    }
                    if(failed) break;
                }
                if(state.result.size()>best.size()) best=List.copyOf(state.result);
                if(!failed) return Map.of("status","complete","entries",state.result.stream().map(Entry::json).toList());
            }
            return Map.of("status","incomplete","entries",best.stream().map(Entry::json).toList(),
                "message","در محدوده محاسبه برنامه کامل یافت نشد؛ محدودیت‌ها را بررسی کنید یا دوباره محاسبه کنید.");
        }
    }
    private static final class TimeUnitSeconds {static final long TEN=10_000_000_000L;}
}
