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
            } else {
                System.out.println(userInput + ": command not found");
            }
        }
    }
}