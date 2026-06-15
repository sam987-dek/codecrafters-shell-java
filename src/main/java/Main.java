import java.util.Scanner;

public class Main {
    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");

            String userInput = scanner.nextLine();

            if (userInput.equals("exit")) {
                break;
            }

            if (userInput.startsWith("echo ")) {
                System.out.println(userInput.substring(5));
            } 
            else if (userInput.startsWith("type ")) {

                String command = userInput.substring(5);

                if (command.equals("echo") ||
                    command.equals("exit") ||
                    command.equals("type")) {

                    System.out.println(command + " is a shell builtin");
                } else {
                    System.out.println(command + ": not found");
                }
            } 
            else {
                System.out.println(userInput + ": command not found");
            }
        }
    }
}