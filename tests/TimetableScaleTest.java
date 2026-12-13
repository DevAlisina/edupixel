import java.util.*;

public final class TimetableScaleTest {
    private static Map<String,Object> row(Object... pairs) {
        var result=new LinkedHashMap<String,Object>();
        for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);
        return result;
    }
    record Fixture(Map<String,Object> draft,List<Map<String,Object>> classes,List<Map<String,Object>> teachers,List<Map<String,Object>> subjects) {
        TimetableSolver.Problem problem(){return new TimetableSolver.Problem(draft,classes,teachers,subjects);}
    }
    static Fixture fixture(int classCount,int teacherCount,int hours) {
        var draft=new LinkedHashMap<>(Timetable.empty());
        var classes=new ArrayList<Map<String,Object>>();
        var teachers=new ArrayList<Map<String,Object>>();
        var subjects=new ArrayList<Map<String,Object>>();
        var curriculum=new ArrayList<Map<String,Object>>();
        var qualifications=new ArrayList<Map<String,Object>>();
        var policies=new ArrayList<Map<String,Object>>();
        for(int i=1;i<=classCount;i++)classes.add(row("id",i,"name","Class "+i,"grade_level",String.valueOf(7+(i-1)%6),"shift",""));
        for(int i=1;i<=6;i++){
            subjects.add(row("id",i,"name","Subject "+i));
            for(int g=7;g<=12;g++)curriculum.add(row("grade",String.valueOf(g),"subject_id",i,"hours",hours));
        }
        for(int i=1;i<=teacherCount;i++){
            teachers.add(row("id",i,"full_name","Teacher "+i));
            // Each teacher has two subject specializations; shared capacity is constrained.
            for(int g=7;g<=12;g++)for(int subject:new int[]{1+(i-1)%6,1+(i+2)%6})
                qualifications.add(row("teacher_id",i,"subject_id",subject,"grade",String.valueOf(g)));
            policies.add(row("teacher_id",i,"daily",6,"weekly",36,"classes",List.of(),"unavailable",List.of()));
        }
        draft.put("curriculum",curriculum);draft.put("qualifications",qualifications);draft.put("teachers",policies);
        draft.put("preferences",row("gaps",2,"spread",5,"balance",2,"seconds",15));
        return new Fixture(draft,classes,teachers,subjects);
    }
    static void scale(int classes,int teachers,int hours) {
        var fixture=fixture(classes,teachers,hours);
        long start=System.nanoTime();
        var solved=fixture.problem().solve(new Random(104L+classes));
        if(!"complete".equals(solved.get("status")))throw new AssertionError("Scale "+classes+": "+solved.get("status")+" "+solved.get("message")+" "+solved.get("errors"));
        fixture.draft.put("entries",solved.get("entries"));
        var validation=fixture.problem().validate(true);
        if(!Boolean.TRUE.equals(validation.get("valid"))||Timetable.number(validation.get("scheduled"))!=classes*6L*hours)
            throw new AssertionError("Invalid scale schedule: "+validation);
        System.out.printf(Locale.ROOT,"PASS %d classes / %d teachers / %d lessons in %.3f s, score %s%n",
            classes,teachers,classes*6*hours,(System.nanoTime()-start)/1e9,solved.get("score"));
    }
    static void locksAndConstraints() {
        var f=fixture(1,2,1);
        f.draft.put("curriculum",List.of(row("grade","7","subject_id",1,"hours",1)));
        f.draft.put("qualifications",List.of(row("grade","7","subject_id",1,"teacher_id",1),row("grade","7","subject_id",1,"teacher_id",2)));
        f.draft.put("teachers",List.of(row("teacher_id",1,"daily",0,"weekly",0,"classes",List.of(),"unavailable",List.of()),
            row("teacher_id",2,"daily",6,"weekly",36,"classes",List.of(),"unavailable",List.of())));
        f.draft.put("entries",List.of(row("class_id",1,"subject_id",1,"teacher_id",1,"day",2,"period",3,"time_locked",true)));
        var solved=f.problem().solve(new Random(42));
        if(!"complete".equals(solved.get("status")))throw new AssertionError(solved);
        var e=Timetable.rows(solved.get("entries")).getFirst();
        if(Timetable.id(e,"teacher_id")!=2||Timetable.id(e,"day")!=2||Timetable.id(e,"period")!=3||!Timetable.flag(e,"time_locked"))
            throw new AssertionError("Independent time lock not preserved");
        f.draft.put("entries",List.of(row("class_id",1,"subject_id",1,"teacher_id",1,"day",2,"period",3,"locked",true)));
        if(!"invalid".equals(f.problem().solve(new Random(42)).get("status")))throw new AssertionError("Invalid full lock accepted");
        f.draft.put("entries",List.of());
        f.draft.put("teachers",List.of(row("teacher_id",1,"daily",0,"weekly",0,"classes",List.of(),"unavailable",List.of()),
            row("teacher_id",2,"daily",6,"weekly",36,"classes",List.of(),"restrict_classes",true,"unavailable",List.of())));
        if(!"invalid".equals(f.problem().solve(new Random(42)).get("status")))throw new AssertionError("Restricted class accepted");
        System.out.println("PASS independent time locks, full locks and explicit class restrictions");
    }
    public static void main(String[] args){
        locksAndConstraints();
        scale(6,8,6);scale(18,25,5);scale(36,50,5);scale(72,100,5);
    }
}
