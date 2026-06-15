import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        // TODO: Uncomment the code below to pass the first stage
        // System.out.print("$ ");
         Scanner scanner = new Scanner(System.in);
        // System.out.print("$ ");
        //    // String userInput = scanner.nextLine();
        // System.out.println(userInput + ": command not found");

         while (true) {
            System.out.print("$ ");
            String userInput = scanner.nextLine();
         if (userInput.equals("exit")) {

                break;

            }
            System.out.println(userInput + ": command not found");
        }
        //  while (true) {

        //     System.out.print("$ ");

        //     String userInput = scanner.nextLine();

        //     if (userInput.equals("exit")) {

        //         break;

        //     }

        //     System.out.println(userInput + ": command not found");

        // }
    }
}
