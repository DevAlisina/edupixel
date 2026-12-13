import java.util.*;

final class TimetableSolver {
    private TimetableSolver() {}
    record Course(long classId,long subjectId) {}
    record Entry(Course course,long teacher,int day,int period,boolean locked,boolean timeLocked) {
        Map<String,Object> json() {return Map.of("class_id",course.classId(),"subject_id",course.subjectId(),
            "teacher_id",teacher,"day",day,"period",period,"locked",locked,"time_locked",timeLocked);}
    }
    record Qualification(long teacher,long subject,String grade) {}
    record Position(long resource,int day,int period) {}
    record Teacher(int daily,int weekly,Set<Long> classes,Set<Integer> unavailable,boolean restricted) {}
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
        final Map<Course,List<Entry>> timeLocks=new HashMap<>();
        final Map<Position,Course> reservedTimes=new HashMap<>();
        final int gapWeight,spreadWeight,balanceWeight,seconds;
        final Map<Long,Integer> capacities=new HashMap<>();
        final int[] dailyCapacity=new int[6];

        Problem(Map<String,Object> draft,List<Map<String,Object>> classRows,List<Map<String,Object>> teacherRows,List<Map<String,Object>> subjectRows) {
            var preferences=Timetable.object(draft.getOrDefault("preferences",Map.of()));
            gapWeight=Timetable.integer(preferences.getOrDefault("gaps",3),0,10);
            spreadWeight=Timetable.integer(preferences.getOrDefault("spread",5),0,10);
            balanceWeight=Timetable.integer(preferences.getOrDefault("balance",2),0,10);
            seconds=Timetable.integer(preferences.getOrDefault("seconds",10),1,30);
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
                    Timetable.integer(row.get("weekly"),0,384),allowed,unavailable,Timetable.flag(row,"restrict_classes")||!allowed.isEmpty()))!=null)
                    throw new IllegalArgumentException("تنظیم استاد تکراری است.");
            }
            for(long t:teachers.keySet()) policies.putIfAbsent(t,new Teacher(64,384,Set.of(),Set.of(),false));
            for(var row:Timetable.rows(draft.get("assignments"))) {
                var c=course(row);
                long teacher=Timetable.id(row,"teacher_id");
                if(!needs.containsKey(c)||!teachers.containsKey(teacher)||fixedTeachers.putIfAbsent(c,teacher)!=null)
                    throw new IllegalArgumentException("تخصیص ثابت معتبر نیست.");
            }
            for(var row:Timetable.rows(draft.get("entries"))) {
                var c=course(row);
                entries.add(new Entry(c,Timetable.id(row,"teacher_id"),Timetable.integer(row.get("day"),0,5),
                    Timetable.integer(row.get("period"),0,15),Timetable.flag(row,"locked"),Timetable.flag(row,"time_locked")));
            }
            for(var e:entries) if(e.timeLocked()&&!e.locked()) {
                timeLocks.computeIfAbsent(e.course(),k->new ArrayList<>()).add(e);
                reservedTimes.put(new Position(e.course().classId(),e.day(),e.period()),e.course());
            }
            for(var c:needs.keySet()) {
                var possible=teachers.keySet().stream().filter(t->eligible(c,t)).toList();
                candidates.put(c,possible);
                if(possible.isEmpty()) errors.add("استاد واجد صلاحیت برای "+label(c)+" وجود ندارد.");
            }
            if(classes.isEmpty()) errors.add("برای این سال تحصیلی صنفی ثبت نشده است.");
            for(var t:policies.entrySet()) {
                var allowedOffsets=new HashSet<Integer>();
                for(var c:needs.keySet()) if(candidates.get(c).contains(t.getKey())) allowedOffsets.add(offset(c.classId()));
                int weekly=0;
                for(int d=0;d<6;d++) {
                    var available=new BitSet(64);
                    for(int start:allowedOffsets) for(int p=0;p<periods[d];p++)
                        if(!t.getValue().unavailable().contains(d*64+start+p)) available.set(start+p);
                    int daily=Math.min(t.getValue().daily(),available.cardinality());
                    dailyCapacity[d]+=daily;weekly+=daily;
                }
                capacities.put(t.getKey(),Math.min(weekly,t.getValue().weekly()));
            }
            // Each group is a necessary upper bound, not an independent allocation.
            var demand=new LinkedHashMap<String,Integer>();
            var eligibleByGroup=new HashMap<String,Set<Long>>();
            for(var c:needs.keySet()) {
                String key=grade(c.classId())+" — "+name(subjects.get(c.subjectId()));
                demand.merge(key,needs.get(c),Integer::sum);
                eligibleByGroup.computeIfAbsent(key,k->new HashSet<>()).addAll(candidates.get(c));
            }
            for(var group:demand.entrySet()) {
                int capacity=eligibleByGroup.get(group.getKey()).stream().mapToInt(capacities::get).sum();
                if(capacity<group.getValue()) errors.add("کمبود ظرفیت "+group.getKey()+": "+(group.getValue()-capacity)+" زنگ.");
            }
            if(capacities.values().stream().mapToInt(Integer::intValue).sum()<needs.values().stream().mapToInt(Integer::intValue).sum())
                errors.add("ظرفیت کل اساتید کمتر از نصاب است.");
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
                && (!p.restricted()||p.classes().contains(c.classId()))
                && (!fixedTeachers.containsKey(c)||fixedTeachers.get(c)==t);
        }
        final class State {
            final Map<Position,Entry> classSlots=new HashMap<>(),teacherSlots=new HashMap<>();
            final Map<Course,Long> assigned=new HashMap<>();
            final Map<Course,Integer> count=new HashMap<>();
            final Map<Long,Integer> load=new HashMap<>();
            final Map<Position,Integer> dayLoad=new HashMap<>();
            final List<Entry> result=new ArrayList<>();
            final Map<Course,int[]> distribution=new HashMap<>();
            final Map<Position,Long> teacherDayMasks=new HashMap<>();
            String check(Entry e) {
                Course c=e.course(); long t=e.teacher();
                if(!needs.containsKey(c)) return "مضمون خارج از نصاب: "+label(c);
                if(!eligible(c,t)) return "استاد "+teacherName(t)+" برای "+label(c)+" مجاز نیست.";
                if(e.period()>=periods[e.day()]) return "زنگ خارج از محدوده: "+label(c);
                int absolute=offset(c.classId())+e.period();
                if(policies.get(t).unavailable().contains(e.day()*64+absolute)) return "استاد در این زنگ حضور ندارد: "+teacherName(t);
                var reserved=reservedTimes.get(new Position(c.classId(),e.day(),e.period()));
                if(reserved!=null&&!reserved.equals(c))return "زنگ برای مضمون دیگری قفل شده است: "+label(c);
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
                distribution.computeIfAbsent(c,k->new int[6])[e.day()]++;
                teacherDayMasks.merge(new Position(t,e.day(),0),1L<<(offset(c.classId())+e.period()),(a,b)->a|b);
            }
            void undo(int size) {
                while(result.size()>size) {
                    Entry e=result.removeLast();Course c=e.course();long t=e.teacher();
                    classSlots.remove(new Position(c.classId(),e.day(),e.period()));
                    teacherSlots.remove(new Position(t,e.day(),offset(c.classId())+e.period()));
                    if(count.merge(c,-1,Integer::sum)==0) assigned.remove(c);
                    load.merge(t,-1,Integer::sum);dayLoad.merge(new Position(t,e.day(),0),-1,Integer::sum);
                    distribution.get(c)[e.day()]--;
                    var key=new Position(t,e.day(),0);
                    teacherDayMasks.put(key,teacherDayMasks.get(key)&~(1L<<(offset(c.classId())+e.period())));
                }
            }
            int slotCost(Entry e) {
                int repeat=distribution.getOrDefault(e.course(),new int[6])[e.day()];
                int absolute=offset(e.course().classId())+e.period();
                long old=teacherDayMasks.getOrDefault(new Position(e.teacher(),e.day(),0),0L);
                long mask=old|(1L<<absolute);
                int gaps=64-Long.numberOfLeadingZeros(mask)-Long.numberOfTrailingZeros(mask)-Long.bitCount(mask);
                int before=old==0?0:64-Long.numberOfLeadingZeros(old)-Long.numberOfTrailingZeros(old)-Long.bitCount(old);
                return spreadWeight*repeat*4+gapWeight*(gaps-before);
            }
            long score() {
                long result=0;
                for(int[] days:distribution.values()) for(int n:days) result+=(long)spreadWeight*n*(n-1);
                for(long t:teachers.keySet()) {
                    long n=load.getOrDefault(t,0);
                    result+=(long)balanceWeight*n*n;
                    for(int d=0;d<6;d++) {
                        long mask=teacherDayMasks.getOrDefault(new Position(t,d,0),0L);
                        if(mask!=0)result+=(long)gapWeight*(64-Long.numberOfLeadingZeros(mask)-Long.numberOfTrailingZeros(mask)-Long.bitCount(mask));
                    }
                }
                return result;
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
            int weekly=capacities.values().stream().mapToInt(Integer::intValue).sum();
            return Map.of("valid",issues.isEmpty()&&missing.isEmpty(),"errors",issues,"missing",missing,
                "demand",demand,"scheduled",state.result.size(),"capacity",weekly,
                "daily_capacity",Arrays.stream(dailyCapacity).boxed().toList(),"score",state.score());
        }
        List<Entry> options(State state,Course c,long t) {
            var options=new ArrayList<Entry>();
            for(int d=0;d<6;d++) for(int p=0;p<periods[d];p++) {
                var e=new Entry(c,t,d,p,false,false);
                if(state.check(e)==null) options.add(e);
            }
            return options;
        }
        private boolean bestContains(List<Entry> entries,Entry lock) {
            return entries.stream().anyMatch(e->e.course().equals(lock.course())&&e.day()==lock.day()&&e.period()==lock.period()&&e.timeLocked());
        }
        private boolean place(State state,Course c,long teacher,Random random) {
            int mark=state.result.size();
            for(var lock:timeLocks.getOrDefault(c,List.of())) {
                var e=new Entry(c,teacher,lock.day(),lock.period(),false,true);
                if(state.check(e)!=null){state.undo(mark);return false;}state.add(e);
            }
            int remaining=needs.get(c)-state.count.getOrDefault(c,0);
            if(remaining<0){state.undo(mark);return false;}
            var policy=policies.get(teacher);
            if(policy.weekly()-state.load.getOrDefault(teacher,0)<remaining){state.undo(mark);return false;}
            for(int i=0;i<remaining;i++) {
                var opts=options(state,c,teacher);
                if(opts.isEmpty()){state.undo(mark);return false;}
                Collections.shuffle(opts,random);
                Entry best=null;int cost=Integer.MAX_VALUE;
                for(var e:opts) {
                    int candidate=state.slotCost(e);
                    if(candidate<cost){cost=candidate;best=e;}
                }
                state.add(best);
            }
            return true;
        }
        private List<Long> choices(State state,Course c,Random random) {
            var eligible=new ArrayList<>(candidates.get(c));
            if(state.assigned.containsKey(c))eligible.removeIf(t->!t.equals(state.assigned.get(c)));
            Collections.shuffle(eligible,random);
            if(balanceWeight>0)eligible.sort(Comparator.comparingDouble(t->(double)state.load.getOrDefault(t,0)/Math.max(1,capacities.get(t))));
            return eligible;
        }
        private boolean regularCalendar() {
            return entries.stream().noneMatch(e->e.locked()||e.timeLocked())
                &&classes.keySet().stream().map(this::offset).distinct().count()<=1
                &&policies.values().stream().allMatch(p->p.unavailable().isEmpty()&&p.daily()>=Arrays.stream(periods).max().orElse(0));
        }
        // Assign complete courses before coloring the class/teacher multigraph.
        // A regular bipartite graph decomposes into perfect matchings, one for each time slot.
        private State colorSchedule(Random random,long deadline) {
            var courseOrder=new ArrayList<>(needs.keySet());
            Collections.shuffle(courseOrder,random);
            courseOrder.sort(Comparator.comparingDouble(c->(double)candidates.get(c).size()/needs.get(c)));
            int n=courseOrder.size(),depth=0,steps=0;
            var assignments=new HashMap<Course,Long>();
            var loads=new HashMap<Long,Integer>();
            var frames=new ArrayList<List<Long>>();
            int[] next=new int[n];
            while(depth>=0&&depth<n&&steps++<Math.max(10000,n*100)&&System.nanoTime()<deadline&&!Thread.currentThread().isInterrupted()) {
                Course c=courseOrder.get(depth);
                if(frames.size()==depth) {
                    var choices=new ArrayList<>(candidates.get(c));
                    Collections.shuffle(choices,random);
                    choices.sort(Comparator.comparingDouble(t->(double)loads.getOrDefault(t,0)/Math.max(1,capacities.get(t))));
                    frames.add(choices);next[depth]=0;
                }
                var choices=frames.get(depth);
                if(next[depth]>=choices.size()) {
                    frames.removeLast();depth--;
                    if(depth>=0){Course previous=courseOrder.get(depth);long t=assignments.remove(previous);loads.merge(t,-needs.get(previous),Integer::sum);}
                    continue;
                }
                long t=choices.get(next[depth]++);
                if(loads.getOrDefault(t,0)+needs.get(c)>capacities.get(t))continue;
                assignments.put(c,t);loads.merge(t,needs.get(c),Integer::sum);depth++;
            }
            if(depth!=n)return null;
            var classIds=new ArrayList<>(classes.keySet());
            var teacherIds=new ArrayList<>(teachers.keySet());
            var classIndex=new HashMap<Long,Integer>();
            var teacherIndex=new HashMap<Long,Integer>();
            for(int i=0;i<classIds.size();i++)classIndex.put(classIds.get(i),i);
            for(int i=0;i<teacherIds.size();i++)teacherIndex.put(teacherIds.get(i),i);
            int size=Math.max(classIds.size(),teacherIds.size());
            // Dummy edges regularize the graph, including unused teachers and empty periods.
            int[][] multiplicity=new int[size][size];
            int[] left=new int[size],right=new int[size];
            var real=new HashMap<Long,List<Course>>();
            for(var c:courseOrder){
                int i=classIndex.get(c.classId()),j=teacherIndex.get(assignments.get(c)),count=needs.get(c);
                multiplicity[i][j]+=count;left[i]+=count;right[j]+=count;
                var lessons=real.computeIfAbsent((long)i*size+j,k->new ArrayList<>());
                for(int k=0;k<count;k++)lessons.add(c);
            }
            for(int i=0,j=0;i<size;i++)while(left[i]<slots){
                while(j<size&&right[j]==slots)j++;
                if(j>=size)throw new IllegalStateException("Invalid matching degree");
                int count=Math.min(slots-left[i],slots-right[j]);
                multiplicity[i][j]+=count;left[i]+=count;right[j]+=count;
            }
            var times=new ArrayList<int[]>();
            for(int d=0;d<6;d++)for(int p=0;p<periods[d];p++)times.add(new int[]{d,p});
            // Alternate days before filling the next period to spread repeated subjects.
            times.sort(Comparator.comparingInt(t->t[1]));
            var state=new State();
            for(var time:times) {
                if(System.nanoTime()>=deadline||Thread.currentThread().isInterrupted())return null;
                int[] matched=new int[size];Arrays.fill(matched,-1);
                var order=new ArrayList<Integer>();
                for(int i=0;i<size;i++)order.add(i);
                Collections.shuffle(order,random);
                for(int i:order)if(!augment(i,multiplicity,matched,new boolean[size],size,random))return null;
                for(int j=0;j<size;j++){
                    int i=matched[j];multiplicity[i][j]--;
                    var lessons=real.get((long)i*size+j);
                    if(lessons==null||lessons.isEmpty())continue;
                    int best=0,cost=Integer.MAX_VALUE;
                    for(int k=0;k<lessons.size();k++){
                        var c=lessons.get(k);
                        var e=new Entry(c,teacherIds.get(j),time[0],time[1],false,false);
                        int score=state.slotCost(e);
                        if(score<cost){cost=score;best=k;}
                    }
                    var c=lessons.remove(best);
                    var e=new Entry(c,teacherIds.get(j),time[0],time[1],false,false);
                    if(state.check(e)!=null)return null;state.add(e);
                }
            }
            return state;
        }
        private boolean augment(int i,int[][] graph,int[] matched,boolean[] seen,int size,Random random){
            int start=random.nextInt(size);
            for(int k=0;k<size;k++){
                int j=(start+k)%size;
                if(graph[i][j]==0||seen[j])continue;
                seen[j]=true;
                if(matched[j]<0||augment(matched[j],graph,matched,seen,size,random)){matched[j]=i;return true;}
            }
            return false;
        }
        Map<String,Object> solve() {return solve(new Random());}
        Map<String,Object> solve(Random random) {
            var initial=new State();
            var problems=new ArrayList<>(errors);
            var reserved=new HashSet<Position>();
            for(var e:entries) if(e.locked()) {
                String error=initial.check(e);
                if(error==null){initial.add(e);reserved.add(new Position(e.course().classId(),e.day(),e.period()));}
                else problems.add(error);
            }
            for(var e:entries) if(e.timeLocked()&&!e.locked()) {
                if(!needs.containsKey(e.course())||e.period()>=periods[e.day()]||
                    !reserved.add(new Position(e.course().classId(),e.day(),e.period())))
                    problems.add("قفل زمانی ناسازگار: "+label(e.course()));
            }
            for(var c:timeLocks.keySet())if(timeLocks.get(c).size()+initial.count.getOrDefault(c,0)>needs.getOrDefault(c,0))
                problems.add("تعداد قفل‌های زمانی بیش از نصاب: "+label(c));
            if(!problems.isEmpty()) return Map.of("status","invalid","errors",problems);
            long deadline=System.nanoTime()+seconds*1_000_000_000L;
            List<Entry> best=List.copyOf(initial.result); long bestScore=Long.MAX_VALUE;
            boolean complete=false; int visited=0;
            if(regularCalendar()) {
                for(int attempt=0;attempt<4&&System.nanoTime()<deadline&&!Thread.currentThread().isInterrupted();attempt++){
                    State colored=colorSchedule(random,deadline);
                    if(colored==null)continue;
                    long score=colored.score();
                    if(!complete||score<bestScore){best=List.copyOf(colored.result);bestScore=score;}
                    complete=true;
                }
                if(complete)return Map.of("status","complete","entries",best.stream().map(Entry::json).toList(),"score",bestScore,"visited",visited);
            }
            for(int attempt=0;attempt<24&&System.nanoTime()<deadline&&!Thread.currentThread().isInterrupted();attempt++){
                var state=new State();initial.result.forEach(state::add);
                var order=new ArrayList<>(needs.keySet());
                order.removeIf(c->state.count.getOrDefault(c,0)==needs.get(c)&&!timeLocks.containsKey(c));
                Collections.shuffle(order,random);
                order.sort(Comparator.comparingInt((Course c)->timeLocks.containsKey(c)?0:1)
                    .thenComparingDouble(c->(double)candidates.get(c).size()/needs.get(c)));
                int n=order.size(),depth=0,steps=0;
                var frames=new ArrayList<List<Long>>();
                int[] next=new int[n],marks=new int[n];
                while(depth>=0&&steps++<Math.max(3000,n*20)&&System.nanoTime()<deadline&&!Thread.currentThread().isInterrupted()){
                    if(depth==n){
                        long score=state.score();
                        if(!complete||score<bestScore){best=List.copyOf(state.result);bestScore=score;}
                        complete=true;break;
                    }
                    if(!complete&&state.result.size()>best.size()&&timeLocks.entrySet().stream().allMatch(x->x.getValue().stream().allMatch(lock->state.result.stream().anyMatch(e->e.course().equals(lock.course())&&e.day()==lock.day()&&e.period()==lock.period()&&e.timeLocked()))))best=List.copyOf(state.result);
                    Course c=order.get(depth);
                    if(frames.size()==depth) {
                        var options=choices(state,c,random);
                        var repeated=new ArrayList<Long>();
                        for(long t:options){repeated.add(t);repeated.add(t);}
                        frames.add(repeated);next[depth]=0;marks[depth]=state.result.size();
                    }
                    var options=frames.get(depth);
                    if(next[depth]>=options.size()){
                        frames.removeLast();depth--;
                        if(depth>=0)state.undo(marks[depth]);
                        continue;
                    }
                    long teacher=options.get(next[depth]++);visited++;
                    if(place(state,c,teacher,random))depth++;
                }
                if(complete&&(attempt>=2||System.nanoTime()+100_000_000L>=deadline))break;
            }
            if(complete)return Map.of("status","complete","entries",best.stream().map(Entry::json).toList(),"score",bestScore,"visited",visited);
            var partial=best;
            if(!timeLocks.entrySet().stream().allMatch(x->x.getValue().stream().allMatch(lock->bestContains(partial,lock))))
                best=List.of();
            return Map.of("status","incomplete","entries",best.stream().map(Entry::json).toList(),"visited",visited,
                "message","در محدوده محاسبه برنامه کامل یافت نشد؛ این نتیجه به معنای اثبات ناممکن بودن نیست.");
        }
    }
}
