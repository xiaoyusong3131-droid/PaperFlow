import java.io.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.util.JavacTask;
public class ParseSources {
  public static void main(String[] args)throws Exception {
    JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics=new DiagnosticCollector<>();
    try(StandardJavaFileManager fm=compiler.getStandardFileManager(diagnostics,null,null)){
      JavacTask task=(JavacTask)compiler.getTask(null,fm,diagnostics,
        Arrays.asList("-proc:none","--release","17","-encoding","UTF-8"),null,
        fm.getJavaFileObjectsFromStrings(Arrays.asList(args)));
      for(Object tree:task.parse()){}
      for(Diagnostic<?> d:diagnostics.getDiagnostics()){
        if(d.getKind()==Diagnostic.Kind.ERROR)throw new AssertionError(d.toString());
      }
    }
    System.out.println("Java syntax parsed: "+args.length+" files");
  }
}
