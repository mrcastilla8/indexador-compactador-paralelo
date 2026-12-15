import java.io.RandomAccessFile;
import java.io.IOException;

public class DataIndex {
private static PP_Library LIB = new PP_Library();
private static int n=5;
//----------------------------------------------------------------
//----------------------------------------------------------------
//----------------------------------------------------------------
public static String BufferToString(byte[] BUFFER) {
String CADENA="";
int L = BUFFER.length;
    for(int i=0;i<=L-1;i++) {
        CADENA = CADENA + (char)BUFFER[i];
    }
    return CADENA;
}
//----------------------------------------------------------------
public static void Index() throws IOException, InterruptedException {
RandomAccessFile RAF1 = new RandomAccessFile("PPCCPP.DAT","r");
//RandomAccessFile RAF2 = new RandomAccessFile("PPCCPP.IDX","rw");
int N,W=21;
byte[] BUFFER = new byte[W];
long T = RAF1.length();
String CADENA;
String E1,E2;
int TMP;
int SIZE[] = {0,  4,4,4,4,4};
    if(T%W==0) {
       N = ((int)T)/W;
       int P[][] = new int[N+1][n+1];
       for(int j=1;j<=n;j++) {
           for(int i=1;i<=N;i++) {
               P[i][j] = i; 
           }
       }
       //------------------------------------------
       for(int k=1;k<=n;k++) {
           for(int h=1;h<=N-1;h++) {
               for(int i=1;i<=N-h;i++) {
                   RAF1.seek((P[i][k]-1)*W+1);  //i-esimo registro
                   RAF1.read(BUFFER);
                   CADENA = BufferToString(BUFFER);
                   E1 = CADENA.substring((k-1)*SIZE[k],k*SIZE[k]);
                   RAF1.seek((P[i+1][k]-1)*W+1);  //(i+1)-esimo registro
                   RAF1.read(BUFFER);
                   CADENA = BufferToString(BUFFER);
                   E2 = CADENA.substring((k-1)*SIZE[k],k*SIZE[k]);
                   if(E1.compareTo(E2)>0) {
                      TMP = P[i][k];
                      P[i][k] = P[i+1][k];
                      P[i+1][k] = TMP;
                   }
               }
           }
       } //k
       RAF1.close();

       System.out.println("----------------------------");
       System.out.println(" Indice                     ");
       System.out.println("----------------------------");
       for(int i=1;i<=N;i++) {
           for(int j=1;j<=n;j++) {
               System.out.print(P[i][j] + "\t");
           }
           System.out.println();
       }
       System.out.println("----------------------------");

    }
    else {
       //ERROR
    }


}
//----------------------------------------------------------------
public static void main(String[] args) throws IOException, InterruptedException {
    Index();
}
//----------------------------------------------------------------
}
