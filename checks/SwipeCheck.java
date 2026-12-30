package io.github.aiexile.flykit;

public final class SwipeCheck {
    private static int tests;
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
        tests++;
    }
    private static Swipe begin(float x, float y, int side) {
        return Swipe.begin(x,y,400,840,side,Swipe.DEFAULT_CORNER);
    }

    public static void main(String[] args) {
        check(begin(38,400,0)==null, "away from edge");
        check(begin(10,20,0)==null, "status area");
        check(begin(200,839,0)==null, "home area");
        check(Swipe.cornerRadius(0)==40 && Swipe.cornerRadius(15)==40, "small corners");
        check(Swipe.cornerRadius(-1)==48 && Swipe.cornerRadius(Float.NaN)==48, "unavailable metrics");
        check(Swipe.cornerRadius(80)==56 && Swipe.cornerRadius(500)==56, "large corners capped");
        float phone=Swipe.cornerRadius(160/3.5f);
        check(Math.abs(phone-48.94f)<.01f,"PLZ110 rounded edge");
        for (float r : new float[]{40,48,phone,56}) {
            for (float w : new float[]{347,754}) for (int dir:new int[]{1,-1}) {
                float edge=dir==1 ? 0 : w;
                check(Swipe.begin(edge+dir*(r-1),346,w,347,0,r)!=null, "inner boundary");
                check(Swipe.begin(edge+dir*(r+1),346,w,347,0,r)==null, "outer boundary");
                check(Swipe.begin(edge+dir*60,346,w,347,0,r)==null, "old bottom band");
            }
        }
        check(begin(399,800,1)==null && begin(1,400,2)==null, "opposite side");
        check(Swipe.isReplayDown(274814620,274814619,274814620), "ColorOS copy");
        check(!Swipe.isReplayDown(274814620,274814620,274814620), "real down");
        check(!Swipe.isReplayDown(274814620,274814630,274814631), "new stream");
        check(Swipe.insideNavigation(45,2607,1216,2640,42,42,77),"home zone");
        check(Swipe.insideNavigation(4,2530,1216,2640,42,42,77),"left back zone");
        check(Swipe.insideNavigation(1211,2480,1216,2640,42,42,77),"right back zone");
        check(!Swipe.insideNavigation(68,2490,1216,2640,42,42,77),"left interior");
        check(!Swipe.insideNavigation(1110,2510,1216,2640,42,42,77),"right interior");
        check(Swipe.insideNavigation(1110,2530,1216,2640,42,42,112),"different home height");
        check(Swipe.insideNavigation(69,2490,1216,2640,70,42,77),"asymmetric back width");
        for (int side=1; side<=2; side++) {
            boolean left = side==1;
            float x0 = left ? 4 : 396, sign = left ? 1 : -1;
            for (int y=0;y<840-Swipe.DEFAULT_CORNER;y++) {
                check(begin(x0,y,side)==null, "all side starts rejected");
            }
            check(begin(x0,836,left?Swipe.RIGHT:Swipe.LEFT)==null,"disabled corner");
            for (int dx=0; dx<=70; dx++) for (int dy=0; dy<=70; dy++) {
                Swipe t = begin(left ? dx : 400-dx,840-dy,side);
                check((t!=null) == (dx*dx+dy*dy<=Swipe.DEFAULT_CORNER*Swipe.DEFAULT_CORNER), "quarter circle boundary");
            }
            Swipe c=begin(x0,836,side);
            check(c!=null && c.left==left, "bottom corner");
            check(!c.diagonal(x0+sign*2,834), "jitter");
            check(!c.diagonal(x0+sign*2,828), "mostly vertical");
            check(!c.diagonal(x0+sign*8,834), "mostly horizontal");
            check(c.diagonal(x0+sign*3,833), "claim before app scroll");
            check(c.diagonal(x0+sign*4,832) && !c.canShow(x0+sign*4,832), "early claim without wheel");
            check(c.diagonal(x0+sign*6,828), "10dp diagonal");
            check(!c.canShow(x0+sign*4,770) && !c.canShow(x0+sign*70,832), "straight after jitter");
            check(!c.canShow(x0+sign*30,796) && c.canShow(x0+sign*31,796), "direction at reveal");
            check(!c.traveled(x0+sign*30,796) && c.traveled(x0+sign*31,796), "50dp slop");
            check(!c.retreated(x0+sign*31,796) && c.retreated(x0,836), "short release and return");
            float nearEdge = left ? 38 : 362;
            Swipe rounded = Swipe.begin(nearEdge,802,400,840,side,Swipe.MAX_CORNER);
            check(rounded.canShow(nearEdge+sign*38,764), "reveal from a large rounded corner");
            check(!rounded.retreated(nearEdge+sign*34,768), "jitter after reveal");
            check(rounded.retreated(nearEdge+sign*12,790), "return to starting finger position");
            check(rounded.retreated(x0,836), "return to physical corner");
            check(!rounded.retreated(400-x0,836), "opposite corner does not cancel");
            check(!c.canReopen(x0+sign*37,799), "no reopening beside the corner boundary");
            check(c.canReopen(x0+sign*41,795), "repeat after clearing the physical corner");
            check(!rounded.canReopen(nearEdge+sign*24,778), "no reopening beside the initial touch");
            check(rounded.canReopen(nearEdge+sign*31,771), "repeat from a rounded corner");
            for (int d=14; d<=200; d++) {
                check(c.straight(x0+sign*d,835) && !c.diagonal(x0+sign*d,835),"back");
                check(c.straight(x0+sign,836-d) && !c.diagonal(x0+sign,836-d),"home");
                check(!c.straight(x0+sign*d,836-d) && c.diagonal(x0+sign*d,836-d),"diagonal");
            }
        }
        int[][] traces = {{1160,2620},{45,2607},{4,2530},{1211,2480},{135,2630},{1075,2630},
                {22,2622},{1190,2607},{68,2490},{1110,2510}};
        for (int[] t:traces) {
            Swipe s = Swipe.begin(t[0]/3.5f,t[1]/3.5f,1216/3.5f,2640/3.5f,Swipe.BOTH,phone);
            float x=(t[0]<608?270:946)/3.5f, y=2360/3.5f;
            check(s!=null && s.canShow(x,y), "PLZ110 geometry");
            for (int n=2; n<=Swipe.MAX+1; n++) {
                Swipe.Arc arc=new Swipe.Arc(s,n);
                check(arc.index(x,y,8)==-1 && !s.retreated(x,y),"empty release inside arc");
            }
        }
        int[] pixels=new int[160*160];
        check(IconCrop.inset(pixels,160)==0,"transparent logo");
        java.util.Arrays.fill(pixels,0xff00bb55);
        check(IconCrop.inset(pixels,160)==0,"fully opaque");
        for (int y=0;y<160;y++) for (int x=0;x<160;x++)
            if (x<6 || y<6 || x>=154 || y>=154) pixels[y*160+x]=0;
        int inset=IconCrop.inset(pixels,160);
        check(inset>=6 && inset<=9,"transparent padding");
        pixels[80*160+80]=0;
        check(IconCrop.inset(pixels,160)==0,"intentional transparent center");
        for (int y=0;y<160;y++) for (int x=0;x<160;x++)
            pixels[y*160+x]=Math.hypot(x-79.5,y-79.5)<72 ? 0xff00bb55 : 0x33000000;
        check(IconCrop.inset(pixels,160)>=8 && IconCrop.inset(pixels,160)<=11,"circular shadow");
        for (int n=2; n<=Swipe.MAX+1; n++) {
            Swipe.Arc small=new Swipe.Arc(320,480,true,n);
            Swipe.Arc large=new Swipe.Arc(480,840,true,n);
            check(small.radius < large.radius && small.radius==200 && large.radius==230,"responsive reach");
            for (int[] size:new int[][]{{347,754},{754,347},{320,480},{240,320},{400,840},{840,400},{640,960},{960,640}}) {
                int w=size[0], h=size[1];
                Swipe.Arc l=new Swipe.Arc(w,h,true,n);
                Swipe.Arc r=new Swipe.Arc(w,h,false,n);
                check(l.iconRadius>=14.99 && l.iconRadius<=22,"icon bounds");
                check(l.radius>=200 && l.radius<=230,"reach bounds");
                if (n==3 && Math.min(w,h)==347) check(Math.abs(l.radius-200)<1,"15T reach");
                for (int i=0; i<n; i++) {
                    check(Math.abs(l.x(i)+r.x(i)-w)<.001 && l.y(i)==r.y(i),"mirrored");
                    for (Swipe.Arc p: new Swipe.Arc[]{l,r}) {
                        float x=p.x(i), y=p.y(i);
                        float margin=p.iconRadius+p.ring;
                        check(x>=margin && x<=w-margin && y>=margin && y<=h-margin,"arc inside display");
                        if (i>0) {
                            double gap=Math.hypot(x-p.x(i-1),y-p.y(i-1));
                            check(gap>2*p.iconRadius+p.ring && gap+.001>=2*p.tapRadius,"no overlap");
                        }
                        check(p.index(x,y,8)==i && p.tap(x,y)==i,"slide and tap");
                        check(p.index(x,h,8)==-1 || y>h-45,"outside arc");
                        check(p.index(p.left?0:w,h,8)==-1 && p.tap(p.left?0:w,h)==-1,"empty release");
                    }
                }
            }
        }
        System.out.println("OK "+tests+" gesture, arc and icon checks");
    }
}
