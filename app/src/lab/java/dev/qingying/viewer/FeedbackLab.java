package dev.qingying.viewer;

/** Exercise filtering without loading a feed, switching sessions or contacting a service. */
final class FeedbackLab {
    private final Lab lab;
    FeedbackLab(Lab lab){this.lab=lab;}
    private HomePanel panel(String uid){
        lab.a.lib.user=uid;
        HomePanel home=new HomePanel(lab.a.main,(source,request)->{throw new AssertionError("Unexpected feed refresh");});
        home.single=true;
        return home;
    }
    void verify(){
        Library lib=lab.a.lib;String original=lib.user;
        Clip one=Lab.item(401),two=Lab.item(402),three=Lab.item(403);
        one.zone=three.zone="音乐";two.mid=one.mid;
        String uid="978001";
        try{
            HomePanel guest=panel("");
            HomePanel.Lane feed=guest.pages[HomePanel.RECOMMEND];
            feed.started=true;feed.records.addAll(java.util.Arrays.asList(one,two,three));feed.draw();
            lab.check(guest.toggleDislike(one)&&feed.rows.getChildCount()==2,"Guest dislike had no effect");
            lab.check(!guest.toggleDislike(one)&&feed.rows.getChildCount()==3,"Guest undo lost card");
            guest.hideRecommendation(one,0);feed.draw();
            lab.check(feed.rows.getChildCount()==1&&feed.records.size()==3,"Author filtering changed backing list");
            HomePanel themed=panel("");themed.copyFrom(guest);
            lab.check(themed.pages[HomePanel.RECOMMEND].rows.getChildCount()==1,"Theme lost temporary hide");
            HomePanel fresh=panel("");
            lab.check(!fresh.pages[HomePanel.RECOMMEND].hidden(one,java.util.Collections.emptySet()),"Guest hide persisted");
            HomePanel first=panel(uid);
            lab.check(first.toggleDislike(two),"Did not store account dislike");
            first.hideRecommendation(one,1);
            HomePanel other=panel("978002");
            lab.check(!other.disliked(two)&&!lib.feedback("zone",one.zone),"Feedback crossed accounts");
            HomePanel restored=panel(uid);
            lab.check(restored.disliked(two)&&lib.feedback("zone",one.zone),"Account feedback missing");
            lab.check(!restored.toggleDislike(two)&&!lib.has(Library.SKIP,two),"Account undo failed");
            lab.check(feed.generation==0&&!feed.loading,"Feedback caused network reload");
        }finally{
            lib.user=uid;lib.forgetAccount();lib.user=original;
        }
    }
}
